// xhci.cpp - small native xHCI driver for ChessOS.
//
// Covers: controller reset/start, command ring, event ring (polled), root hub
// port reset, device addressing, configuration, HID interrupt IN endpoints.
// HID reports are passed to usb_keyboard_report()/usb_mouse_report() in usb.cpp.
//
// Register and TRB layouts follow the xHCI specification (see Linux xhci.h).
#include "xhci.h"
#include "usb.h"
#include "pci.h"
#include "cpu.h"
#include "memory.h"
#include "timer.h"
#include "debug_log.h"
#include "text_utils.h"

const u16 PCI_CLASS_XHCI = 0x0C03;        // USB controller subclass
const u8  PCI_PROGIF_XHCI = 0x30;         // xHCI programming interface

// ---- capability registers ----
const int CAP_CAPLENGTH = 0x00;
const int CAP_HCSPARAMS1 = 0x04;
const int CAP_DBOFF = 0x14;
const int CAP_RTSOFF = 0x18;

// ---- operational registers (relative to base + CAPLENGTH) ----
const int OP_USBCMD = 0x00;
const int OP_USBSTS = 0x04;
const int OP_PAGESIZE = 0x08;
const int OP_CRCR = 0x18;
const int OP_DCBAAP = 0x30;
const int OP_CONFIG = 0x38;
const int OP_PORTSC = 0x400;

const u32 CMD_RUN = 1 << 0;
const u32 CMD_RESET = 1 << 1;
const u32 STS_HALT = 1 << 0;
const u32 STS_CNR = 1 << 11;
const u32 PORTSC_CURRENT_STATUS = 1 << 0;
const u32 PORTSC_PORT_ENABLE = 1 << 1;
const u32 PORTSC_PORT_POWER = 1 << 9;
const u32 PORTSC_PORT_RESET = 1 << 4;
const u32 PORTSC_SPEED_MASK = 0xF << 10;

// ---- runtime registers (base + RTSOFF) ----
// Bytes 0x00..0x1F are MFINDEX; the interrupter register set starts at 0x20.
const int RT_IMAN = 0x20;
const int RT_ERSTSZ = 0x28;
const int RT_ERSTBA = 0x30;
const int RT_ERDP = 0x38;

// ---- TRB control fields ----
const u32 TRB_CYCLE = 1 << 0;
const u32 TRB_IOC = 1 << 5;
const u32 TRB_IDT = 1 << 6;
const u32 TRB_LINK_TOGGLE = 1 << 1;
const u32 TRB_ENABLE_SLOT = 9;
const u32 TRB_ADDR_DEV = 11;
const u32 TRB_CONFIG_EP = 12;
const u32 TRB_SETUP = 2;
const u32 TRB_DATA = 3;
const u32 TRB_STATUS = 4;
const u32 TRB_NORMAL = 1;
const u32 TRB_LINK = 6;
const u32 TRB_TRANSFER_EVENT = 32;
const u32 TRB_COMPLETION_EVENT = 33;
const u32 TRB_PORT_STATUS_EVENT = 34;
const u32 TRB_TYPE_SHIFT = 10;

const int MAX_PORTS = 32;
const int MAX_DEVICES = 16;
const int MAX_HID_ENDPOINTS = 8;
const int CMD_RING_TRBS = 256;
const int EVENT_RING_TRBS = 256;
const int EP_RING_TRBS = 8;

struct Trb {
    u64 parameter;
    u32 status;
    u32 control;
};

struct Ring {
    Trb* trbs;
    u32 count;
    u32 next;                 // next free TRB
    u32 cycle;                // producer cycle bit
};

struct HidEndpoint {
    bool used;
    int slot;
    int endpoint_id;          // 1..31
    int dci;                  // 2*endpoint_id+1 for IN
    u32 max_packet;
    Ring ring;
    u8* buffer;
    u64 transfer_trb_address;
    u32 interface_class;
    u32 interface_subclass;
    u32 interface_protocol;
};

static u64 xhci_base = 0;
static u64 op_base = 0;
static u64 db_base = 0;
static u64 rt_base = 0;
static u64 dcbaa_phys = 0;
static u64* dcbaa = nullptr;
static u32 max_slots = 0;
static u32 num_ports = 0;
static bool xhci_ready = false;

static Ring command_ring;
static Ring event_ring;
static Ring ep0_rings[17];   // one EP0 ring per slot (sharing one broke 2nd device)
static u32 event_next = 0;
static u32 event_cycle = 1;
static HidEndpoint hid_endpoints[MAX_HID_ENDPOINTS];
static int hid_endpoint_count = 0;

// ---- low level memory mapped I/O ----
static u8 mmio_read8(u64 address) { return *(volatile u8*)address; }
static u16 mmio_read16(u64 address) { return *(volatile u16*)address; }
static u32 mmio_read32(u64 address) { return *(volatile u32*)address; }
static void mmio_write32(u64 address, u32 value) { *(volatile u32*)address = value; }
static void mmio_write64(u64 address, u64 value) { *(volatile u64*)address = value; }
static u64 mmio_read64(u64 address) { return *(volatile u64*)address; }
static void memory_barrier() { asm volatile("mfence" ::: "memory"); }

static u64 physical_address(void* pointer) { return (u64)pointer; }

static void log_number(const char* prefix, u64 value, const char* suffix = "\n") {
    Text message;
    message.add(prefix);
    message.add_number((i64)value);
    message.add(suffix);
    debug_log(message.text);
}

// ---- rings ----
static void setup_ring(Ring* ring, u32 count) {
    // Each ring needs one extra TRB for the link back to the beginning.
    ring->trbs = (Trb*)allocate_aligned_memory(sizeof(Trb) * (count + 1), 64);
    ring->count = count;
    ring->next = 0;
    ring->cycle = 1;
    Trb* link = &ring->trbs[count];
    link->parameter = physical_address(ring->trbs);
    link->status = 0;
    link->control = TRB_LINK | TRB_CYCLE;   // no toggle: we re-arm with a stable cycle
    memory_barrier();
}

static void ring_doorbell(int slot, int endpoint) {
    u32 value = (u32)endpoint;
    if (slot == 0) value = 0;   // command ring
    mmio_write32(db_base + (u64)slot * 4, value);
    memory_barrier();
}

static u64 enqueue_trb(Ring* ring, u64 parameter, u32 status, u32 control) {
    u32 index = ring->next;
    Trb* trb = &ring->trbs[index];
    trb->parameter = parameter;
    trb->status = status;
    trb->control = (control & ~(u32)TRB_CYCLE) | (ring->cycle ? TRB_CYCLE : 0);
    ring->next++;
    if (ring->next >= ring->count) ring->next = 0;
    memory_barrier();
    return physical_address(trb);
}

// ---- events ----
struct Event {
    u64 parameter;
    u32 status;
    u32 flags;
    u32 type;
};

static u32 events_consumed = 0;
static u32 last_event_type = 0;
static u32 last_event_status = 0;

static bool next_event(Event* event, bool block) {
    for (;;) {
        Trb* trb = &event_ring.trbs[event_next];
        if ((trb->control & TRB_CYCLE) == (event_cycle ? TRB_CYCLE : 0)) {
            memory_barrier();
            event->parameter = trb->parameter;
            event->status = trb->status;
            event->flags = trb->control;
            event->type = (trb->control >> TRB_TYPE_SHIFT) & 0x3F;
            events_consumed++;
            last_event_type = event->type;
            last_event_status = event->status;
            // Leave the cycle bit alone: the controller owns this entry and
            // toggles the ring's cycle state itself on each wrap. Changing it
            // here would make the next lap look like stale events.
            event_next++;
            if (event_next >= event_ring.count) {
                event_next = 0;
                event_cycle = !event_cycle;
                event_ring.trbs[event_ring.count].control =
                    TRB_LINK | (event_cycle ? TRB_CYCLE : 0);
            }
            mmio_write64(rt_base + RT_ERDP, physical_address(&event_ring.trbs[event_next]));
            memory_barrier();
            return true;
        }
        if (!block) return false;
        cpu_relax();
    }
}

static bool wait_event_type(u32 wanted, Event* event, int max_milliseconds = 2000) {
    u64 give_up = milliseconds_since_start() + (u64)max_milliseconds;
    while (milliseconds_since_start() < give_up) {
        Event e;
        while (next_event(&e, false)) {
            if (e.type == wanted) { *event = e; return true; }
        }
        cpu_relax();
    }
    return false;
}

static bool wait_command(u64 command_trb_address, Event* completion) {
    Event event;
    // Keep the boot bounded: commands normally complete in ms. Waiting seconds
    // here made boot look frozen. 350 ms is plenty; on failure we move on.
    u64 give_up = milliseconds_since_start() + 350;
    while (milliseconds_since_start() < give_up) {
        while (next_event(&event, false)) {
            if (event.type == TRB_COMPLETION_EVENT && event.parameter == command_trb_address) {
                *completion = event;
                return ((event.status >> 24) & 0xFF) == 1;   // COMP_SUCCESS
            }
        }
        cpu_relax();
    }
    debug_log("xhci: command timed out\n");
    log_number("xhci: events consumed ", events_consumed);
    log_number("xhci: last event type ", last_event_type);
    log_number("xhci: last event status ", last_event_status);
    {
        Text dump;
        dump.add("xhci: raw events ");
        for (int i = 0; i < 4; i++) {
            dump.add_hex(event_ring.trbs[i].control);
            dump.add_char(' ');
        }
        dump.add("\n");
        debug_log(dump.text);
        log_number("xhci: ERDP ", mmio_read64(rt_base + RT_ERDP));
        log_number("xhci: ERSTSZ ", mmio_read32(rt_base + RT_ERSTSZ));
        log_number("xhci: IMAN ", mmio_read32(rt_base + RT_IMAN));
    }
    return false;
}

static bool issue_command(u64 parameter, u32 status, u32 control, Event* completion) {
    u64 address = enqueue_trb(&command_ring, parameter, status, control);
    ring_doorbell(0, 0);
    return wait_command(address, completion);
}

// ---- USB control transfers ----
static u64 make_setup(u8 request_type, u8 request, u16 value, u16 index, u16 length) {
    u8 packet[8];
    packet[0] = request_type;
    packet[1] = request;
    packet[2] = (u8)value;
    packet[3] = (u8)(value >> 8);
    packet[4] = (u8)index;
    packet[5] = (u8)(index >> 8);
    packet[6] = (u8)length;
    packet[7] = (u8)(length >> 8);
    u64 result = 0;
    for (int i = 0; i < 8; i++) result |= (u64)packet[i] << (8 * i);
    return result;
}

static bool wait_transfer(u64 trb_address, u32* transferred) {
    Event event;
    // Short bounded wait so a missing/unresponsive device cannot stall boot.
    u64 give_up = milliseconds_since_start() + 400;
    while (milliseconds_since_start() < give_up) {
        while (next_event(&event, false)) {
            if (event.type == TRB_TRANSFER_EVENT && event.parameter == trb_address) {
                if (transferred != nullptr) *transferred = event.status & 0xFFFFFF;
                // Completion code is in status[31:24]; flags[31:24] is the slot ID.
                u32 code = (event.status >> 24) & 0xFF;
                if (code != 1) {
                    log_number("xhci: transfer code ", code);
                    log_number("xhci: transfer len ", *transferred);
                }
                return code == 1;
            }
        }
        cpu_relax();
    }
    debug_log("xhci: transfer timed out\n");
    log_number("xhci: events consumed ", events_consumed);
    log_number("xhci: last event type ", last_event_type);
    log_number("xhci: last event code ", (u64)((last_event_status >> 24) & 0xFF));
    return false;
}

static bool control_request(int slot, u8* buffer, u8 request_type, u8 request,
                            u16 value, u16 index, u16 length, bool in, u32* transferred) {
    Ring* ep0 = &ep0_rings[slot % 17];
    u64 setup = make_setup(request_type, request, value, index, length);
    u64 setup_trb = enqueue_trb(ep0, setup, 8,
                               TRB_SETUP << TRB_TYPE_SHIFT | TRB_IDT |
                               (in ? (3 << 16) : (2 << 16)));
    (void)setup_trb;
    if (length > 0) {
        enqueue_trb(ep0, physical_address(buffer), length,
                    TRB_DATA << TRB_TYPE_SHIFT | TRB_IOC | (in ? (1 << 16) : 0));
    }
    u64 status_trb = enqueue_trb(ep0, 0, 0,
                                TRB_STATUS << TRB_TYPE_SHIFT | TRB_IOC | (in ? 0 : (1 << 16)));
    ring_doorbell(slot, 1);
    if (!wait_transfer(status_trb, transferred)) return false;
    return true;
}

// ---- endpoint configuration ----
static bool configure_endpoint(int slot, HidEndpoint& endpoint, u32 last_context) {
    u32 context_size = 32;
    u8* input = (u8*)allocate_aligned_memory(context_size * 32, 64);
    u32* control = (u32*)input;
    int dci = endpoint.endpoint_id * 2 + 1;   // EP1 IN -> DCI 3
    endpoint.dci = dci;
    control[0] = 0;                         // no drop
    // Add BOTH the slot context and the endpoint context. Updating only the
    // endpoint leaves Context Entries at 1 and QEMU rejects the command.
    control[1] = (1 << 0) | (1 << dci);

    // Slot context: bump Context Entries (Last Valid Endpoint) to this DCI.
    u32* slot_context = (u32*)(input + context_size);
    slot_context[0] = (u32)last_context << 27 | (1 << 27);   // LAST_CTX = DCI

    u32* ep = (u32*)(input + context_size * (u32)dci);
    int interval = 4;                       // 16 microframes, polling every 2 ms
    ep[0] = (u32)interval << 16;            // EP_INTERVAL
    ep[1] = (7 << 3) | (3 << 1) | (endpoint.max_packet << 16); // INT_IN, 3 errors
    ep[2] = (u32)physical_address(endpoint.ring.trbs) | 1;    // DCS = 1
    ep[3] = 0;
    ep[4] = 8;                              // average TRB length
    memory_barrier();

    Event completion;
    bool ok = issue_command(physical_address(input), 0,
                            (TRB_CONFIG_EP << TRB_TYPE_SHIFT) | ((u32)slot << 24), &completion);
    if (!ok) {
        debug_log("xhci: configure endpoint failed\n");
        log_number("xhci: config completion code ", (u64)((completion.status >> 24) & 0xFF));
    }
    return ok;
}

// ---- device enumeration ----
static bool add_device(int port, u32 port_status) {
    if (max_slots == 0 || num_ports == 0) return false;
    Event completion;
    if (!issue_command(0, 0, TRB_ENABLE_SLOT << TRB_TYPE_SHIFT, &completion)) return false;
    // Command Completion Event puts the slot ID in flags[31:24].
    int slot = (int)((completion.flags >> 24) & 0xFF);
    if (slot <= 0 || slot > (int)max_slots) {
        log_number("xhci: bad slot ", (u64)slot);
        return false;
    }

    u32 context_size = 32;
    u8* output = (u8*)allocate_aligned_memory(context_size * 32, 64);
    dcbaa[slot] = physical_address(output);

    u8* input = (u8*)allocate_aligned_memory(context_size * 32, 64);
    u32* control = (u32*)input;
    control[0] = 0;
    control[1] = (1 << 0) | (1 << 1);       // slot + endpoint 0

    u32* slot_context = (u32*)(input + context_size);
    u32 speed = (port_status & PORTSC_SPEED_MASK) >> 10;
    slot_context[0] = (1 << 27) | (speed << 20);     // LAST_CTX = 1
    slot_context[1] = ((u32)port << 16) | 0;         // root hub port, max exit latency 0
    slot_context[2] = 0;
    slot_context[3] = 0;

    // scratch endpoint 0 ring used only for control transfers
    Ring& this_ep0 = ep0_rings[slot % 17];
    if (this_ep0.trbs == nullptr) {
        setup_ring(&this_ep0, 16);
    }

    u32* ep0_context = (u32*)(input + context_size * 2);
    ep0_context[0] = 0;
    ep0_context[1] = (4 << 3) | (3 << 1) | (8 << 16);  // control, 3 errors, 8 bytes
    ep0_context[2] = (u32)physical_address(this_ep0.trbs) | 1;
    ep0_context[3] = 0;
    ep0_context[4] = 8;
    memory_barrier();

    if (!issue_command(physical_address(input), 0,
                       (TRB_ADDR_DEV << TRB_TYPE_SHIFT) | ((u32)slot << 24), &completion)) {
        debug_log("xhci: address device failed\n");
        return false;
    }
    wait_milliseconds(2);

    u8 descriptor[256];
    u32 transferred = 0;
    if (!control_request(slot, descriptor, 0x80, 6, (u16)0x0100, 0, 18, true, &transferred)) {
        debug_log("xhci: get device descriptor failed\n");
        return false;
    }
    log_number("xhci: device class ", descriptor[4]);

    if (!control_request(slot, descriptor, 0x00, 9, 1, 0, 0, false, &transferred)) {
        debug_log("xhci: set configuration failed\n");
        return false;
    }
    wait_milliseconds(2);

    u8 config[256];
    if (!control_request(slot, config, 0x80, 6, (u16)0x0200, 0, 255, true, &transferred)) {
        debug_log("xhci: get config descriptor failed\n");
        return false;
    }
    u32 total = config[2] | ((u32)config[3] << 8);
    if (total > sizeof(config)) total = sizeof(config);

    int interface_class = 0;
    int interface_subclass = 0;
    int interface_protocol = 0;
    for (u32 offset = 0; offset + 2 <= total; ) {
        u8 length = config[offset];
        u8 type = config[offset + 1];
        if (length < 2 || offset + length > total) break;
        if (type == 4) {   // interface
            interface_class = config[offset + 5];
            interface_subclass = config[offset + 6];
            interface_protocol = config[offset + 7];
        } else if (type == 5 && interface_class == 3) {  // HID interrupt endpoint
            u8 address = config[offset + 2];
            u8 attributes = config[offset + 3];
            u32 max_packet = config[offset + 4] | ((u32)config[offset + 5] << 8);
            if ((address & 0x80) && (attributes & 3) == 3 && max_packet != 0 &&
                hid_endpoint_count < MAX_HID_ENDPOINTS - 1) {
                HidEndpoint& hid = hid_endpoints[hid_endpoint_count++];
                hid.used = true;
                hid.slot = slot;
                hid.endpoint_id = address & 0x0F;
                hid.dci = (address & 0x0F) * 2 + 1;
                hid.max_packet = max_packet;
                hid.interface_class = interface_class;
                hid.interface_subclass = interface_subclass;
                hid.interface_protocol = interface_protocol;
                hid.buffer = (u8*)allocate_aligned_memory(64, 64);
                setup_ring(&hid.ring, EP_RING_TRBS);
                if (configure_endpoint(slot, hid, hid.dci)) {
                    // one interrupt IN transfer, re-armed when it completes
                    hid.transfer_trb_address = enqueue_trb(&hid.ring,
                        physical_address(hid.buffer), 64,
                        TRB_NORMAL << TRB_TYPE_SHIFT | TRB_IOC);
                    ring_doorbell(slot, hid.endpoint_id);
                    log_number("xhci: hid endpoint ", (u64)hid.endpoint_id);
                } else {
                    hid.used = false;
                    hid_endpoint_count--;
                }
            }
        }
        offset += length;
    }
    return true;
}

// ---- public API ----
void xhci_setup() {
    PciDevice device = pci_find_device_by_class(PCI_CLASS_XHCI);
    if (!device.found) {
        debug_log("xhci: controller not found\n");
        return;
    }
    // The subclass may also be OHCI/EHCI/UHCI: only prog-if 0x30 is xHCI.
    u32 class_register = pci_read(device, PCI_CLASS);
    if (((class_register >> 8) & 0xFF) != PCI_PROGIF_XHCI) {
        debug_log("xhci: USB controller found, but not xHCI\n");
        return;
    }

    u32 command = pci_read(device, PCI_COMMAND);
    pci_write(device, PCI_COMMAND, command | 0x2 | 0x4);   // memory space + bus master
    log_number("xhci: PCI command ", pci_read(device, PCI_COMMAND));

    u64 bar0 = pci_read(device, PCI_BAR0);
    u64 bar1 = pci_read(device, PCI_BAR1);
    xhci_base = bar0 & ~0xFULL;
    if ((bar0 & 0x6) == 0x4) xhci_base |= bar1 << 32;   // 64-bit BAR
    if (xhci_base > 0xFFFFFFFFULL) {
        debug_log("xhci: controller above 4 GB is not supported\n");
        return;
    }

    u8 caplength = mmio_read8(xhci_base + CAP_CAPLENGTH);
    u32 hcs1 = mmio_read32(xhci_base + CAP_HCSPARAMS1);
    max_slots = hcs1 & 0xFF;
    num_ports = (hcs1 >> 24) & 0xFF;
    u32 dboff = mmio_read32(xhci_base + CAP_DBOFF) & ~3U;
    u32 rtsoff = mmio_read32(xhci_base + CAP_RTSOFF) & ~0x1FU;
    op_base = xhci_base + caplength;
    db_base = xhci_base + dboff;
    rt_base = xhci_base + rtsoff;
    Text regs;
    regs.add("xhci: base 0x"); regs.add_hex(xhci_base);
    regs.add(" cap "); regs.add_number(caplength);
    regs.add(" dboff "); regs.add_number(dboff);
    regs.add(" rtsoff "); regs.add_number(rtsoff);
    regs.add("\n");
    debug_log(regs.text);
    log_number("xhci: slots ", max_slots);
    log_number("xhci: ports ", num_ports);

    // halt, then reset the controller
    u32 cmd = mmio_read32(op_base + OP_USBCMD) & ~1U;
    mmio_write32(op_base + OP_USBCMD, cmd);
    for (int i = 0; i < 150 && !(mmio_read32(op_base + OP_USBSTS) & STS_HALT); i++) wait_milliseconds(1);
    mmio_write32(op_base + OP_USBCMD, CMD_RESET);
    for (int i = 0; i < 150 && (mmio_read32(op_base + OP_USBCMD) & CMD_RESET); i++) wait_milliseconds(1);
    for (int i = 0; i < 150 && (mmio_read32(op_base + OP_USBSTS) & STS_CNR); i++) wait_milliseconds(1);

    // 4 KB pages
    mmio_write32(op_base + OP_PAGESIZE, 1);

    dcbaa = (u64*)allocate_aligned_memory(sizeof(u64) * (max_slots + 1), 64);
    dcbaa_phys = physical_address(dcbaa);
    mmio_write64(op_base + OP_DCBAAP, dcbaa_phys);
    mmio_write32(op_base + OP_CONFIG, max_slots);

    setup_ring(&command_ring, CMD_RING_TRBS);
    mmio_write64(op_base + OP_CRCR, physical_address(command_ring.trbs) | 1);

    setup_ring(&event_ring, EVENT_RING_TRBS);
    u64* erst = (u64*)allocate_aligned_memory(16, 64);
    erst[0] = physical_address(event_ring.trbs);
    erst[1] = EVENT_RING_TRBS;
    mmio_write32(rt_base + RT_IMAN, 0x2);   // enable interrupter (polled)
    mmio_write32(rt_base + RT_ERSTSZ, 1);
    {
        Text dump;
        dump.add("xhci: rt bytes ");
        for (int i = 0; i < 8; i++) { dump.add_hex(mmio_read32(rt_base + (u64)i * 4)); dump.add_char(' '); }
        dump.add("\n"); debug_log(dump.text);
    }
    log_number("xhci: ERSTSZ writeback ", mmio_read32(rt_base + RT_ERSTSZ));
    mmio_write64(rt_base + RT_ERSTBA, physical_address(erst));
    mmio_write64(rt_base + RT_ERDP, physical_address(event_ring.trbs));
    memory_barrier();

    mmio_write32(op_base + OP_USBCMD, CMD_RUN);
    for (int i = 0; i < 500 && (mmio_read32(op_base + OP_USBSTS) & STS_HALT); i++) wait_milliseconds(1);
    if (mmio_read32(op_base + OP_USBSTS) & STS_HALT) {
        debug_log("xhci: controller failed to start\n");
        return;
    }
    xhci_ready = true;
    debug_log("xhci: controller running\n");

    // power and reset all root hub ports, enumerate connected devices
    for (u32 port = 1; port <= num_ports && port <= MAX_PORTS; port++) {
        u64 address = op_base + OP_PORTSC + (u64)(port - 1) * 16;
        u32 status = mmio_read32(address);
        mmio_write32(address, (status & ~(PORTSC_PORT_RESET | PORTSC_PORT_ENABLE)) |
                              PORTSC_PORT_ENABLE | (1 << 1));
        wait_milliseconds(3);
        status = mmio_read32(address);
        if (!(status & PORTSC_CURRENT_STATUS)) continue;
        mmio_write32(address, (status & ~PORTSC_PORT_RESET) | PORTSC_PORT_RESET);
        for (int i = 0; i < 40 && (mmio_read32(address) & PORTSC_PORT_RESET); i++) wait_milliseconds(1);
        status = mmio_read32(address);
        if (status & PORTSC_CURRENT_STATUS) {
            wait_milliseconds(10);
            log_number("xhci: device on port ", port);
            add_device((int)port, status);
        }
    }
}

void xhci_poll() {
    if (!xhci_ready) return;
    Event event;
    while (next_event(&event, false)) {
        if (event.type == TRB_TRANSFER_EVENT) {
            int slot = (event.flags >> 24) & 0xFF;
            int endpoint_id = (event.flags >> 16) & 0x1F;
            for (int i = 0; i < hid_endpoint_count; i++) {
                HidEndpoint& hid = hid_endpoints[i];
                if (!hid.used || hid.slot != slot || hid.endpoint_id != endpoint_id) continue;
                u32 length = event.status & 0xFFFFFF;
                if (length > 64) length = 64;
                if (hid.interface_protocol == 1) {
                    usb_keyboard_report(hid.buffer, (int)length);
                } else if (hid.interface_protocol == 2 || hid.buffer[0] != 0) {
                    usb_mouse_report(hid.buffer, (int)length);
                }
                // re-arm the interrupt IN transfer
                hid.transfer_trb_address = enqueue_trb(&hid.ring,
                    physical_address(hid.buffer), 64,
                    TRB_NORMAL << TRB_TYPE_SHIFT | TRB_IOC);
                ring_doorbell(slot, endpoint_id);
                break;
            }
        }
    }
}

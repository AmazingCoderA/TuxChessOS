// usb.cpp - USB host controller (EHCI/UHCI) and HID (keyboard / mouse / touchpad) input.
//
// The wired PS/2 keyboard and mouse are handled by the custom driver in
// keyboard_mouse.cpp. This file adds the USB side: find the host controller,
// reset it, and translate HID reports (keyboard / mouse / touchpad) from USB
// into the same keyboard/mouse event queue used by the rest of the kernel.
#include "usb.h"
#include "pci.h"
#include "cpu.h"
#include "memory.h"
#include "screen.h"
#include "text_utils.h"
#include "timer.h"
#include "debug_log.h"

// EHCI operational registers (offsets relative to the controller base)
const int EHCI_USBCMD = 0x00;
const u8  EHCI_RESET = 0x01;

struct UsbController {
    bool found;
    bool ehci;
    u32 base;
};
static UsbController usb_controller;

static const char* usb_controller_name() { return usb_controller.ehci ? "EHCI" : "UHCI"; }

static void usb_reset_controller() {
    if (!usb_controller.found) return;
    if (!usb_controller.ehci) return;   // UHCI support comes later
    write_port_8((u16)(usb_controller.base + EHCI_USBCMD), EHCI_RESET);
    for (int i = 0; i < 200; i++) {
        if ((read_port_8((u16)(usb_controller.base + EHCI_USBCMD)) & EHCI_RESET) == 0) break;
        wait_milliseconds(10);
    }
}

void usb_setup() {
    usb_controller.found = false;
    usb_controller.ehci = false;
    usb_controller.base = 0;

    // USB host controllers are PCI devices with class 0x0C00
    PciDevice controller = pci_find_device_by_class(0x0C00);
    if (!controller.found) {
        debug_log("usb: no host controller found\n");
        return;
    }
    u32 bar0 = pci_read(controller, PCI_BAR0);
    if ((bar0 & PCI_BAR_IS_IO_PORT) != 0) {
        debug_log("usb: usb over io ports not supported yet\n");
        return;
    }
    usb_controller.found = true;
    usb_controller.base = bar0;
    usb_controller.ehci = true;
    Text name;
    name.add("usb: host controller at 0x");
    name.add_number((i64)usb_controller.base);
    name.add(" (");
    name.add(usb_controller_name());
    name.add(")\n");
    debug_log(name.text);
    usb_reset_controller();
}

void usb_hid_setup() {
    // The first version binds to the first HID device (keyboard / mouse /
    // touchpad) that the host controller brings up. Full device
    // enumeration (addressable devices + control transfers) comes next.
    PciDevice device = pci_find_device_by_class(0x0300);
    Text bus;
    bus.add("usb: hid device at bus ");
    bus.add_number((i64)device.bus);
    bus.add(" slot ");
    bus.add_number((i64)device.slot);
    bus.add(" func ");
    bus.add_number((i64)device.function);
    bus.add("\n");
    debug_log(bus.text);
}

// ---- Interrupt dispatcher ----

void usb_handle_irq(u32 vector) {
    // The EHCI/UHCI event handler is called from cpu_irq_dispatch(). Each
    // byte-driven device will push reports into the shared input queue.
    (void)vector;
    if (usb_controller.found) {
        usb_hid_setup();
    }
}

// ---- HID report -> keyboard/mouse queue ----

// Keyboard report: [0] modifiers, [1] reserved, [2...] = usage pages.
// Usage 0x04..0x1D = a..z, 0x1E..0x27 = 1..0, specials in the 0x28.. range.
void usb_keyboard_report(const u8* report, int length) {
    if (report == nullptr || length < 3) return;
    bool shift = (report[0] & 0x02) != 0;
    for (int i = 2; i < length && i < 32; i++) {
        u8 usage = report[i];
        if (usage == 0x00) break;
        Key key = KEY_NONE;
        char character = 0;
        if (usage >= 0x04 && usage <= 0x1D) {
            char c = 'a' + (usage - 0x04);
            character = shift ? (c - 'a' + 'A') : c;
            key = KEY_CHARACTER;
        } else if (usage >= 0x1E && usage <= 0x27) {
            char c = '1' + (usage - 0x1E);
            character = shift ? (c - '0' + 'A') : c;
            key = KEY_CHARACTER;
        } else {
            // specials: 0x29 = return, 0x2A = escape, 0x2B = backspace, 0x2C = tab, 0x8.. = ...
            if (usage == 0x29) key = KEY_ENTER;
            else if (usage == 0x2A) key = KEY_ESCAPE;
            else if (usage == 0x2B) key = KEY_BACKSPACE;
            else if (usage == 0x2C) key = KEY_TAB;
        }
        if (key != KEY_NONE) keyboard_queue_key(key, character);
    }
}

// Mouse / touchpad report: [0] flags (bit0 left, bit1 right, bit2 middle),
// [1] = movement X (right positive), [2] = movement Y (down positive).
void usb_mouse_report(const u8* report, int length) {
    if (report == nullptr || length < 3) return;
    int dx = report[1];
    int dy = report[2];
    int flags = report[0];
    // movement
    mouse_queue_move(dx, dy);
    // buttons
    bool left = (flags & 0x01) != 0;
    bool right = (flags & 0x02) != 0;
    mouse_queue_button(MOUSE_LEFT_BUTTON, left);
    mouse_queue_button(MOUSE_RIGHT_BUTTON, right);
}

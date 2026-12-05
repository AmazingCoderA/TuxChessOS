#include "cpu.h"
#include "text_utils.h"
#include "screen.h"
#include "usb.h"

// One entry of the Interrupt Descriptor Table (IDT). The CPU reads these to
// find the code to run for an exception. That code's address is split in three parts.
struct __attribute__((packed)) IdtEntry {
    u16 address_low;
    u16 code_segment;
    u8  stack_table;      // 0 = use the current stack
    u8  type;             // 0x8E = "present, kernel level, interrupt gate"
    u16 address_middle;
    u32 address_high;
    u32 reserved;
};

struct __attribute__((packed)) IdtPointer {
    u16 size_minus_one;
    u64 address;
};

const int ERROR_COUNT = 20;          // exceptions 0..19 (see exceptions.asm)
const int IRQ_VECTOR_FIRST = 32;     // PIC: interrupt n -> vector n + 0x20
const int IRQ_VECTOR_COUNT = 16;     // vectors 32..47
const u8 INTERRUPT_GATE_TYPE = 0x8E;
const u64 PAGE_FAULT = 14;

static IdtEntry idt[ERROR_COUNT + IRQ_VECTOR_COUNT];
extern "C" u64 error_entry_points[ERROR_COUNT];   // from exceptions.asm
extern "C" u64 irq_entry_points[IRQ_VECTOR_COUNT];   // from exceptions.asm

static const char* error_names[ERROR_COUNT] = {
    "divide by zero", "debug", "non-maskable interrupt", "breakpoint", "overflow",
    "bound range exceeded", "invalid instruction", "no FPU", "double fault", "(unused)",
    "invalid TSS", "segment not present", "stack fault", "general protection fault",
    "page fault", "(reserved)", "floating point error", "alignment check",
    "machine check", "SSE floating point error"
};

void setup_error_handlers() {
    u16 code_segment;
    asm volatile("mov %%cs, %0" : "=r"(code_segment));

    for (int i = 0; i < ERROR_COUNT; i++) {
        u64 address = error_entry_points[i];
        idt[i].address_low = address & 0xFFFF;
        idt[i].code_segment = code_segment;
        idt[i].stack_table = 0;
        idt[i].type = INTERRUPT_GATE_TYPE;
        idt[i].address_middle = (address >> 16) & 0xFFFF;
        idt[i].address_high = address >> 32;
        idt[i].reserved = 0;
    }

    // Interrupt request lines (0..15 -> vectors 32..47). Every stub pushes a
    // fake error code plus the vector number, so the C dispatcher sees a normal
    // error-style frame and can read the vector from error_number.
    for (int i = 0; i < IRQ_VECTOR_COUNT; i++) {
        u64 address = irq_entry_points[i];
        IdtEntry& entry = idt[ERROR_COUNT + i];
        entry.address_low = address & 0xFFFF;
        entry.code_segment = code_segment;
        entry.stack_table = 0;
        entry.type = INTERRUPT_GATE_TYPE;
        entry.address_middle = (address >> 16) & 0xFFFF;
        entry.address_high = address >> 32;
        entry.reserved = 0;
    }

    IdtPointer pointer;
    pointer.size_minus_one = sizeof(idt) - 1;
    pointer.address = (u64)idt;
    asm volatile("lidt %0" : : "m"(pointer));
}

// Interrupt dispatcher: the stubs hand the frame here. Vector first, frame
// pointer second (both in registers the stub filled before calling).
extern "C" void cpu_irq_dispatch(u32 vector, u64 frame_ptr) {
    (void)frame_ptr;
    usb_handle_irq(vector);
}

// What exceptions.asm pushed on the stack followed by what the CPU pushed.
struct ErrorStackFrame {
    u64 error_number;
    u64 error_code;
    u64 instruction_address;
    u64 code_segment;
    u64 flags;
    u64 stack_pointer;
    u64 stack_segment;
};

extern "C" void cpu_error_handler(ErrorStackFrame* frame) {
    Text message;
    message.add("CPU error: ");
    if (frame->error_number < ERROR_COUNT) {
        message.add(error_names[frame->error_number]);
    }
    message.add(" (#").add_number(frame->error_number).add(")");
    message.add("  at address ").add_hex(frame->instruction_address);
    message.add("  code ").add_hex(frame->error_code);
    if (frame->error_number == PAGE_FAULT) {
        u64 bad_address;
        asm volatile("mov %%cr2, %0" : "=r"(bad_address));   // cr2 is the address that failed
        message.add("  memory ").add_hex(bad_address);
    }
    kernel_panic(message.text);
}

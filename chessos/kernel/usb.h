#pragma once
#include "types.h"
#include "keyboard_mouse.h"

// USB support for the mini build: host controller (EHCI/UHCI) plus the HID
// driver (keyboard / mouse / touchpad). Wired PS/2 devices are handled by the
// custom driver in keyboard_mouse.cpp; USB HID devices are handled here and
// pushed into the very same input queue.

void usb_setup();
void usb_hid_setup();

// Feed one input report from a USB HID keyboard / mouse / touchpad.
void usb_keyboard_report(const u8* report, int length);
void usb_mouse_report(const u8* report, int length);

// Hardware interrupt from a USB host controller.
void usb_handle_irq(u32 vector);

// Poll USB events from the main loop.
void usb_poll();

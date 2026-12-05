#pragma once
#include "types.h"

// Native xHCI (USB 3.0, and USB 1.1/2.0 devices behind it) driver.
// No interrupts are required: the event ring is polled from the main loop.
void xhci_setup();
void xhci_poll();

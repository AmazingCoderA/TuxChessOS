#pragma once

// A tiny ring-0 serial console on COM1 (115200 8N1).
// It uses the same commands as the on-screen shell (/help, /music, ...), so
// you can drive ChessOS from a terminal emulator or a serial cable.
void setup_serial_console();
void poll_serial_console();

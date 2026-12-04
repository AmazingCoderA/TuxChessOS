#include "serial_console.h"
#include "game.h"
#include "sound.h"
#include "debug_log.h"
#include "cpu.h"

// COM1 at 115200 8N1, the same port debug_log() uses. This gives a real
// ring-0 terminal: type commands and read their answers over serial.
const u16 COM1 = 0x3F8;
const u16 COM1_DATA = COM1 + 0;
const u16 COM1_INTERRUPTS = COM1 + 1;
const u16 COM1_FIFO = COM1 + 2;
const u16 COM1_LINE_CONTROL = COM1 + 3;
const u16 COM1_MODEM_CONTROL = COM1 + 4;
const u16 COM1_LINE_STATUS = COM1 + 5;
const u8 LINE_STATUS_DATA_READY = 1;

static bool serial_console_ready = false;
static char line[128];
static int line_length = 0;

static bool streq(const char* a, const char* b) {
    while (*a && *b) {
        if (*a++ != *b++) return false;
    }
    return *a == *b;
}

static void serial_print(const char* text) {
    debug_log(text);
}

void setup_serial_console() {
    write_port_8(COM1_INTERRUPTS, 0x00);
    write_port_8(COM1_LINE_CONTROL, 0x80);
    write_port_8(COM1_DATA, 0x01);           // divisor 1 = 115200 baud
    write_port_8(COM1_INTERRUPTS, 0x00);
    write_port_8(COM1_LINE_CONTROL, 0x03);   // 8 bits, no parity, 1 stop
    write_port_8(COM1_FIFO, 0xC7);
    write_port_8(COM1_MODEM_CONTROL, 0x0B);
    serial_console_ready = true;
    serial_print("\nChessOS serial console ready - type /help for commands\n");
    serial_print("chessos> ");
}

void poll_serial_console() {
    if (!serial_console_ready) return;
    while (read_port_8(COM1_LINE_STATUS) & LINE_STATUS_DATA_READY) {
        char c = (char)read_port_8(COM1_DATA);
        if (c == '\r' || c == '\n') {
            serial_print("\n");
            line[line_length] = 0;
            if (line_length > 0) {
                bool music = streq(line, "/music") || streq(line, "music");
                bool next = streq(line, "/next") || streq(line, "next");
                bool help = streq(line, "/help") || streq(line, "help");
                if (help) {
                    serial_print("/select e2   /move e4   /move e2 e4   /resign\n");
                    serial_print("/offerdraw   /accept   /decline   /undo   /new\n");
                    serial_print("/menu   /music   /next   /view N   /flip   /help\n");
                }
                run_command_line(line);
                // Commands normally print to the screen; mirror the useful
                // ones to the serial terminal too.
                if (music) serial_print(is_music_playing() ? "Music on.\n" : "Music off.\n");
                if (next) {
                    serial_print("Now playing: ");
                    serial_print(current_song_name());
                    serial_print("\n");
                }
            }
            line_length = 0;
            serial_print("chessos> ");
        } else if (c == '\b' || c == 127) {
            if (line_length > 0) {
                line_length--;
                serial_print("\b \b");
            }
        } else if (c >= 32 && c < 127 && line_length < (int)sizeof(line) - 1) {
            line[line_length++] = c;
            char echo[2] = { c, 0 };
            serial_print(echo);
        }
    }
}

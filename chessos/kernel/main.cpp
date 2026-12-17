#include "boot_info.h"
#include "cpu.h"
#include "memory.h"
#include "screen.h"
#include "timer.h"
#include "debug_log.h"
#include "asset_files.h"
#include "keyboard_mouse.h"
#include "usb.h"
#include "sound.h"
#include "chess_rules.h"
#include "chess_ai.h"
#include "board_view.h"
#include "boot_screen.h"
#include "menu.h"
#include "game.h"
#include "ui.h"
#include "math_utils.h"
#include "serial_console.h"

static PiecePictures piece_pictures;

// 0 = go straight to the menu. Set to e.g. 1500 if you want time to read the
// "CHESSOS BIOS" screen. The ORIGINAL waited 7500 ms on every single boot.
// 0 = no key-wait at all. Restores fast boot AND removes the PRESS ANY KEY
// phase entirely, so nothing there can capture input or hang on real
// hardware. wait_for_any_key(0) returns immediately. (wait_for_any_key and
// a nonzero value still exist if you ever want the key press back.)
static const int BOOT_KEY_WAIT_MS = 0;

static void handle_input() {
    InputEvent event;
    while (next_input_event(&event)) {
        if (event.type == EVENT_KEY_PRESS) {
            if (current_screen == SCREEN_MENU) menu_handle_key(event);
            else game_handle_key(event);
        } else if (current_screen == SCREEN_MENU) {
            if (event.type == EVENT_MOUSE_PRESS && event.button == MOUSE_LEFT_BUTTON) {
                menu_handle_click(mouse_x() / CHAR_WIDTH, mouse_y() / CHAR_HEIGHT);
            }
        } else {
            game_handle_mouse(event);
        }
    }
}

static void main_loop() {
    u64 last_blink = 0;
    while (true) {
        check_keyboard_and_mouse();
        usb_poll();
        handle_input();
        poll_serial_console();
        update_sound();

        bool pointer_moved = mouse_has_moved();
        if (pointer_moved && current_screen == SCREEN_GAME) game_mouse_moved();

        // blinking cursors and the laughing animation need a redraw now and then
        u64 blink = milliseconds_since_start() / BLINK_MILLISECONDS;
        if (blink != last_blink) {
            last_blink = blink;
            screen_needs_redraw = true;
        }

        if (current_screen == SCREEN_GAME) game_update();

        if (board_needs_redraw && current_screen == SCREEN_GAME) screen_needs_redraw = true;
        if (screen_needs_redraw) {
            if (current_screen == SCREEN_MENU) draw_menu();
            else draw_game_screen();
            show_everything();
            screen_needs_redraw = false;
        } else if (pointer_moved) {
            // only the pointer moved
            erase_mouse_pointer();
            draw_mouse_pointer(mouse_x(), mouse_y());
        }
        cpu_relax();
    }
}

extern "C" __attribute__((section(".text.start"))) void kernel_start(BootInfo* boot_info) {
    clear_global_variables();
    setup_error_handlers();

    //we were not started by our own loader
    if (boot_info->magic != BOOT_INFO_MAGIC) kernel_panic();

    debug_log("stage: memory\n");
    setup_memory(boot_info);
    debug_log("stage: screen\n");
    setup_screen(boot_info);
    debug_log("stage: timer\n");
    setup_timer();
    debug_log("ChessOS starting\n");
    seed_random(read_cycle_counter());
    debug_log("stage: assets\n");
    setup_asset_files((const u8*)(u64)boot_info->assets_address, boot_info->assets_size);
    debug_log("stage: keyboard\n");
    setup_keyboard_and_mouse();
    debug_log("stage: serial\n");
    setup_serial_console();
    debug_log("stage: rules\n");
    setup_chess_rules();
    debug_log("stage: ai\n");
    debug_log("ChessOS starting\n");

    //music and mouse while the computer thinks
    ai_set_background_work(keep_things_running);

    debug_log("stage: boot screen\n");
    run_boot_screen(boot_info, &piece_pictures);
    debug_log("stage: boot screen done\n");
    setup_board_view(&piece_pictures);
    debug_log("stage: board view\n");
    setup_menu();
    debug_log("stage: menu\n");
    wait_for_any_key(BOOT_KEY_WAIT_MS);
    debug_log("stage: menu ready\n");

    // USB init AFTER the boot screen and menu are ready, so boot never waits
    // on a USB controller. Input then also works from USB keyboards/mice.
    debug_log("stage: usb\n");
    usb_setup();
    usb_hid_setup();
    debug_log("stage: usb ready\n");

    current_screen = SCREEN_MENU;
    screen_needs_redraw = true;
    main_loop();
}

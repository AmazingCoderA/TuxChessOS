#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

/* Small hotkey daemon for the console.
 * Super+Enter  -> switch to tty2 (terminal)
 * Super+Left   -> tty1 (chess)
 * Super+Right  -> tty2 (terminal)
 * Alt+Tab      -> toggle tty1/tty2
 */

static void run_chvt(int n) {
    char buf[16];
    snprintf(buf, sizeof(buf), "%d", n);
    pid_t pid = fork();
    if (pid == 0) {
        execlp("chvt", "chvt", buf, (char*)NULL);
        _exit(127);
    }
    if (pid > 0) waitpid(pid, NULL, 0);
}

static int open_input_devices(int *fds, int maxfds) {
    int count = 0;
    DIR *d = opendir("/dev/input");
    if (!d) return 0;
    struct dirent *de;
    while ((de = readdir(d)) && count < maxfds) {
        if (strncmp(de->d_name, "event", 5) != 0) continue;
        char path[256];
        snprintf(path, sizeof(path), "/dev/input/%s", de->d_name);
        int fd = open(path, O_RDONLY | O_NONBLOCK);
        if (fd < 0) continue;
        unsigned long evbit = 0;
        if (ioctl(fd, EVIOCGBIT(0, sizeof(evbit)), &evbit) < 0) { close(fd); continue; }
        if (!(evbit & (1UL << EV_KEY))) { close(fd); continue; }
        fds[count++] = fd;
    }
    closedir(d);
    return count;
}

int main(void) {
    int fds[64];
    int nfds = 0;
    for (int tries = 0; tries < 30 && nfds == 0; tries++) {
        nfds = open_input_devices(fds, 64);
        if (nfds == 0) sleep(1);
    }
    if (nfds == 0) return 1;

    int super_down = 0;
    int alt_down = 0;
    int cur = 1;

    for (;;) {
        struct input_event ev;
        int got = 0;
        for (int i = 0; i < nfds; i++) {
            ssize_t r = read(fds[i], &ev, sizeof(ev));
            if (r != (ssize_t)sizeof(ev)) continue;
            got = 1;
            if (ev.type != EV_KEY) continue;
            int down = (ev.value == 1 || ev.value == 2);
            int pressed = (ev.value == 1);

            if (ev.code == KEY_LEFTMETA || ev.code == KEY_RIGHTMETA) super_down = down;
            if (ev.code == KEY_LEFTALT || ev.code == KEY_RIGHTALT) alt_down = down;

            if (!pressed) continue;

            if (super_down && ev.code == KEY_ENTER) { cur = 2; run_chvt(2); }
            else if (super_down && ev.code == KEY_LEFT) { cur = 1; run_chvt(1); }
            else if (super_down && ev.code == KEY_RIGHT) { cur = 2; run_chvt(2); }
            else if (super_down && ev.code == KEY_UP) { cur = 1; run_chvt(1); }
            else if (super_down && ev.code == KEY_DOWN) { cur = 2; run_chvt(2); }
            else if (alt_down && ev.code == KEY_TAB) { cur = (cur == 1) ? 2 : 1; run_chvt(cur); }
        }
        if (!got) usleep(30000);

        /* rescan if devices disappeared/appeared (simple) */
        static int tick = 0;
        if (++tick % 3000 == 0) {
            for (int i = 0; i < nfds; i++) close(fds[i]);
            nfds = open_input_devices(fds, 64);
        }
    }
    return 0;
}

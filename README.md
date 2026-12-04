# ChessOS Remix — two tweaked builds

**Russian version:** [README.ru.md](README.ru.md)

Two images, both built from source with GitHub Actions:

| Build | What it is | Size (approx) |
|---|---|---|
| **1. ChessOS (pure)** | Original freestanding ChessOS + tweaks: silent start, fast boot, better BIOS/partition support, ring-0 serial console. No Linux. | ~7 MB |
| **2. Alpine (tweaked)** | Small Alpine Linux (terminal, auto-login root) with a preset toolbox. | ~163 MB |
| **3. Combo** | ChessOS + Alpine in one hybrid ISO (menu: ChessOS / Alpine EN / Alpine RU). | ~170 MB |

Recommended RAM: **512 MB or more** (`-m 512M`). More RAM makes both boot noticeably faster.

---

## What was changed in ChessOS (both builds)

- **Silent by default** — music is off at startup; enable it with `F2` or `/music`.
- **Fast boot** — the old 7.5-second `PRESS ANY KEY` pause is gone.
- **Fast asset loading** — the progress bar and BIOS lines now repaint only their own rectangle instead of copying the whole 1024×768 framebuffer ~300 times.
- **Old BIOS support** — when `INT 13h` extensions are missing, sector 1 contains a small CHS-only loader (`boot/stage1b.asm`) that reads the real stage 2 using drive geometry from `INT 13h AH=08`.
- **Partition layouts** — stage 2 scans the MBR and adds the active partition's start LBA, so the image boots when written into a partition, not only with `dd` to the whole disk.
- **Video fallback** — 24 bpp 1024×768 is accepted in addition to 32 bpp; memory map falls back to `INT 15h AH=88` when E820 is unavailable.
- **Serial terminal** — COM1, 115200 8N1, ring 0. Same commands as the on-screen shell (`/help`, `/music`, `/new`, `/menu`, …):
  `qemu-system-x86_64 -m 512M -drive file=chessos-tweaked.img,format=raw -display none -serial stdio`

ChessOS is a **legacy BIOS** OS: use CSM/Legacy boot and disable Secure Boot. UEFI-only machines without CSM need a VM.

---

## What is inside the Alpine toolbox (combo build)

Small initramfs-based Alpine (~64 MB class image, terminal mode, auto-login as root):

- **Auto network**: wired `eth0` gets DHCP at boot, no command needed.
- **Mini help** printed once after login, in English or Russian (boot menu entry or `lang ru` / `lang en`).
- **Preset commands** (all in `PATH`):

  | Command | Purpose |
  |---|---|
  | `help` | mini reference |
  | `wifi "SSID" "pass"`, `wifi scan`, `wifi off` | Wi-Fi setup |
  | `net status` / `net renew` / `net off` | wired network status |
  | `brightness 50` / `brightness +10` / `brightness -10` | screen brightness |
  | `bt on` / `bt off` / `bt scan` / `bt pair MAC` | Bluetooth (on/off = power toggle, offline) |
  | `web https://…` | console browser (`w3m`, HTTPS enabled) |
  | `torrent "magnet:…"` | lightweight torrent downloader (`aria2`) |
  | `audio file.mp3` | console audio (`mpg123`) |
  | `video file.png` | console image viewer (`cacaview`); for video: `apk add mpv` |
  | `fonts` | list preinstalled fonts (Terminus, Unifont, DejaVu) |
  | `config` | show advanced/fine-tuning config files |
  | `clean` | clear apk cache, logs and `/tmp` |
  | `setup-repos` | refresh repositories + base packages |

- **Repositories** are written at build time from the Alpine version:
  ```sh
  ver=$(cut -d. -f1,2 /etc/alpine-release)
  echo "https://alpinelinux.org/v${ver}/main" > /etc/apk/repositories
  echo "https://alpinelinux.org/v${ver}/community" >> /etc/apk/repositories
  apk update && apk add --no-cache bash curl ca-certificates gcompat libstdc++
  ```
- **Advanced config**: `/etc/advanced.conf` and `/root/.config/chessos-alpine.conf` hold the non-essential fine-tuning combinations (interface names, download directory, browser, video output, language, brightness presets).

---

## Building

### On GitHub (preferred — no heavy local files)

- `ci.yml` — on every push/PR: fast ChessOS build + shell syntax check. Cheap, no Alpine download.
- `release.yml` — on tag `v*` (or manual dispatch with **full build**): builds ChessOS, Alpine and the combo ISO, caches the Alpine base rootfs between runs, and publishes everything to a GitHub Release with `SHA256SUMS`.

Tag and push to release:
```sh
git tag v1.0.0 && git push origin v1.0.0
```

### Locally (optional, needs disk space)

```sh
make -C chessos -j2                       # chessos/chessos.img + chessos.iso
WORKDIR=/tmp/chessos-alpine-work \
  bash alpine/build.sh alpine             # Alpine-only ISO
WORKDIR=/tmp/chessos-alpine-work \
  bash alpine/build.sh combo              # ChessOS + Alpine boot menu
```

Boot the combo ISO in a VM with more RAM:
```sh
qemu-system-x86_64 -m 512M -cdrom dist/chessos-combo.iso
```

---

## Layout

```
chessos/                 upstream ChessOS source + our tweaks
alpine/build.sh          apk-based Alpine image builder (cached rootfs)
alpine/overlay/          configs, presets and commands for the Alpine build
.github/workflows/ci.yml quick checks on every push
.github/workflows/release.yml  full build + release on tags
```

Credits for the original OS: [O-Ayyad/ChessOS](https://github.com/O-Ayyad/ChessOS), art by Paledoptera, MIDI files as listed upstream.

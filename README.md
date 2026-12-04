<div align="center">

![TuxChessOS banner](assets/banner.svg)

# TuxChessOS / ChessOS Remix

**A tiny bootable ChessOS + Alpine Linux toolbox — tweaked for speed, silence, and old hardware.**

<p>
  <a href="https://github.com/AmazingCoderA/TuxChessOS/releases/latest"><img src="https://img.shields.io/github/v/release/AmazingCoderA/TuxChessOS?style=for-the-badge&logo=github&label=Release&color=2ea043" alt="Release"></a>
  <a href="https://github.com/AmazingCoderA/TuxChessOS/releases/latest"><img src="https://img.shields.io/badge/Downloads-ISO%20%2F%20IMG-1f6feb?style=for-the-badge&logo=discogs&logoColor=white" alt="Downloads"></a>
  <a href="https://github.com/AmazingCoderA/TuxChessOS/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/AmazingCoderA/TuxChessOS/ci.yml?style=for-the-badge&label=CI&logo=githubactions&logoColor=white" alt="CI"></a>
  <img src="https://img.shields.io/badge/Platform-x86__64%20BIOS%20%2F%20CSM-8250df?style=for-the-badge&logo=intel&logoColor=white" alt="Platform">
  <img src="https://img.shields.io/badge/RAM-512MB%2B-f0883e?style=for-the-badge&logo=memory&logoColor=white" alt="RAM">
  <a href="https://github.com/AmazingCoderA/TuxChessOS/stargazers"><img src="https://img.shields.io/github/stars/AmazingCoderA/TuxChessOS?style=for-the-badge&logo=github&label=Stars&color=e3b341" alt="Stars"></a>
</p>

<p>
  <a href="README.md"><img src="https://img.shields.io/badge/Language-English-1f6feb?style=for-the-badge" alt="English"></a>
  <a href="README.ru.md"><img src="https://img.shields.io/badge/Язык-Русский-d52b1e?style=for-the-badge" alt="Русский"></a>
</p>

</div>

---

## What is this?

**TuxChessOS** is a small remix project with two personalities in one repo:

- a **tweaked ChessOS** (a tiny freestanding hobby OS that boots into chess),
- a **tiny Alpine Linux terminal toolbox**,
- and a **combo ISO** that lets you boot either one from a menu.

Built from source with GitHub Actions. No heavy local build required.

## 📦 3 builds (what each one is)

| Build | File | What it is | Size |
|---|---|---|---|
| **ChessOS (pure)** | `chessos-tweaked.img` / `.iso` | Original freestanding ChessOS + tweaks. Boots straight into chess. No Linux, no drivers bloat. | ~7 MB |
| **Alpine (tweaked)** | `alpine-tweaked.iso` | Small Alpine Linux (terminal, auto-login root) with handy presets (wifi, web, audio, torrent, etc.). | ~163 MB |
| **Combo** | `chessos-combo.iso` | **Both in one hybrid ISO**. Boot menu: `ChessOS` / `Alpine (EN)` / `Alpine (RU)`. | ~170 MB |

> Recommended RAM: **512 MB+**. More RAM = faster boot.

## ✨ What was tweaked in ChessOS

- 🔇 **Silent by default** — music is OFF at startup (`F2` or `/music` to enable).
- ⚡ **Fast boot** — removed the old 7.5s "PRESS ANY KEY" pause.
- ⚡ **Faster asset loading** — repaints only changed screen regions (not the whole 1024×768 framebuffer).
- 🧩 **Old BIOS support** — CHS fallback loader (`boot/stage1b.asm`) when INT 13h extensions are missing.
- 💽 **Partition/MBR layouts** — stage2 adds active partition LBA, so it can boot from a partition too.
- 🖥️ **Video/memory fallback** — VBE 24bpp accepted + E820/AH=88 memory-map fallback.
- 🧰 **Serial console** — COM1 115200 8N1, ring 0. Commands: `/help`, `/music`, `/new`, `/menu`, etc.

```sh
# run ChessOS headless over serial
qemu-system-x86_64 -m 512M -drive file=chessos-tweaked.img,format=raw -display none -serial stdio
```

> ChessOS is a **legacy BIOS** OS: use CSM/Legacy boot, disable Secure Boot. For UEFI-only machines use a VM.

## 🧰 What's inside Alpine (combo / alpine build)

Small initramfs-based Alpine, terminal mode, auto-login as `root`.

- **Auto network:** wired `eth0` gets DHCP at boot.
- **Mini help:** shown after login (EN/RU).
- **Preset commands:**

| Command | Purpose |
|---|---|
| `help` | mini reference |
| `wifi "SSID" "pass"` / `wifi scan` / `wifi off` | Wi-Fi |
| `net status` / `net renew` / `net off` | wired network |
| `brightness 50` / `brightness +10` / `brightness -10` | screen brightness |
| `bt on` / `bt off` / `bt scan` / `bt pair MAC` | Bluetooth (power on/off, scan, pair) |
| `web https://...` | console browser (`w3m`, HTTPS) |
| `torrent "magnet:..."` | torrent downloader (`aria2`) |
| `audio file.mp3` | console audio (`mpg123`) |
| `video file.png` | console image viewer (`cacaview`); for video: `apk add mpv` |
| `fonts` | list fonts (Terminus, Unifont, DejaVu) |
| `config` | show advanced config |
| `clean` | clean apk cache/logs/tmp |
| `setup-repos` | refresh Alpine repos + base packages |

Configs: `/etc/advanced.conf`, `/root/.config/chessos-alpine.conf`.

## 🚀 Quick start

```sh
# boot combo ISO in QEMU
qemu-system-x86_64 -m 512M -cdrom dist/chessos-combo.iso
```

Download builds from **[Releases](https://github.com/AmazingCoderA/TuxChessOS/releases/latest)**.

## 🏗️ Build

- `ci.yml` — fast check on every push (ChessOS build + shell syntax).
- `release.yml` — full build on tag `v*` (ChessOS + Alpine + Combo) and publishes release assets + `SHA256SUMS`.

```sh
# local (Linux/WSL)
make -C chessos -j2
WORKDIR=/tmp/chessos-alpine-work bash alpine/build.sh alpine
WORKDIR=/tmp/chessos-alpine-work bash alpine/build.sh combo
```

## 🗂️ Project layout

```text
chessos/                ChessOS source + tweaks
alpine/build.sh         Alpine image builder
alpine/overlay/         Alpine configs & commands
assets/banner.svg       README banner
.github/workflows/      CI / Release
```

## Credits

Original OS: [O-Ayyad/ChessOS](https://github.com/O-Ayyad/ChessOS) (art by Paledoptera).  
This repo: tweaks, Alpine toolbox, combo ISO, CI/release automation.

---
<sub>Tags: ChessOS, hobby OS, x86_64 OS, bootable ISO, Alpine Linux, live ISO, BIOS boot, CSM, legacy boot, serial console, lightweight Linux, terminal OS, chess operating system, TuxChessOS</sub>

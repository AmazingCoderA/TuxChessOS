<div align="center">

![TuxChessOS banner](assets/banner.svg)

# TuxChessOS / ChessOS Remix

**Маленькая загрузочная связка: ChessOS + Alpine Linux toolbox — быстрее, тише, дружелюбнее к старому железу.**

<p>
  <a href="https://github.com/AmazingCoderA/TuxChessOS/releases/latest"><img src="https://img.shields.io/github/v/release/AmazingCoderA/TuxChessOS?style=for-the-badge&logo=github&label=Release&color=2ea043" alt="Release"></a>
  <a href="https://github.com/AmazingCoderA/TuxChessOS/releases/latest"><img src="https://img.shields.io/badge/Скачать-ISO%20%2F%20IMG-1f6feb?style=for-the-badge&logo=discogs&logoColor=white" alt="Downloads"></a>
  <a href="https://github.com/AmazingCoderA/TuxChessOS/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/AmazingCoderA/TuxChessOS/ci.yml?style=for-the-badge&label=CI&logo=githubactions&logoColor=white" alt="CI"></a>
  <img src="https://img.shields.io/badge/Платформа-x86__64%20BIOS%20%2F%20CSM-8250df?style=for-the-badge&logo=intel&logoColor=white" alt="Platform">
  <img src="https://img.shields.io/badge/RAM-512MB%2B-f0883e?style=for-the-badge&logo=memory&logoColor=white" alt="RAM">
  <a href="https://github.com/AmazingCoderA/TuxChessOS/stargazers"><img src="https://img.shields.io/github/stars/AmazingCoderA/TuxChessOS?style=for-the-badge&logo=github&label=Stars&color=e3b341" alt="Stars"></a>
</p>

<p>
  <a href="README.md"><img src="https://img.shields.io/badge/Language-English-1f6feb?style=for-the-badge" alt="English"></a>
  <a href="README.ru.md"><img src="https://img.shields.io/badge/Язык-Русский-d52b1e?style=for-the-badge" alt="Русский"></a>
</p>

</div>

---

## Что это?

**TuxChessOS** — ремикс-проект из двух частей:

- **тюнингованный ChessOS** (маленькая freestanding hobby-ОС, которая грузится сразу в шахматы),
- **лёгкий Alpine Linux terminal toolbox**,
- и **combo ISO**, где можно выбрать что грузить из меню.

Сборка из исходников через GitHub Actions.

## 📦 3 сборки (что каждая)

| Сборка | Файл | Что внутри | Размер |
|---|---|---|---|
| **ChessOS (чистая)** | `chessos-tweaked.img` / `.iso` | Оригинальный ChessOS + твики. Сразу в шахматы. Без Linux. | ~7 MB |
| **Alpine (тюнинг)** | `alpine-tweaked.iso` | Маленький Alpine Linux (terminal, auto-login root) с набором утилит. | ~163 MB |
| **Combo** | `chessos-combo.iso` | **Оба в одном hybrid ISO**. Меню: `ChessOS` / `Alpine (EN)` / `Alpine (RU)`. | ~170 MB |

> Рекомендованный RAM: **512 MB+**. Больше RAM = быстрее старт.

## ✨ Что изменено в ChessOS

- 🔇 **Тихий старт** — музыка выключена по умолчанию (`F2` или `/music` чтобы включить).
- ⚡ **Быстрый бут** — убрана пауза 7.5 с «PRESS ANY KEY».
- ⚡ **Быстрая загрузка ассетов** — перерисовка только изменённой области, а не всего кадра 1024×768.
- 🧩 **Старый BIOS** — CHS-fallback загрузчик (`boot/stage1b.asm`), если нет INT 13h extensions.
- 💽 **Разделы/MBR** — stage2 учитывает старт активного раздела (грузится не только с `dd` по всему диску).
- 🖥️ **Видео/память fallback** — VBE 24bpp + E820/AH=88 fallback.
- 🧰 **Serial console** — COM1 115200 8N1, ring 0 (`/help`, `/music`, `/new`, `/menu`, …).

```sh
# ChessOS без GUI, через serial
qemu-system-x86_64 -m 512M -drive file=chessos-tweaked.img,format=raw -display none -serial stdio
```

> ChessOS — **legacy BIOS** ОС: CSM/Legacy boot, Secure Boot выключить. Для UEFI-only без CSM — VM.

## 🧰 Что внутри Alpine

Маленький initramfs-based Alpine, terminal mode, auto-login `root`.

- **Автосеть:** `eth0` получает DHCP при старте.
- **Мини-справка:** после логина (EN/RU).
- **Команды:**

| Команда | Что делает |
|---|---|
| `help` | мини-справка |
| `wifi "SSID" "pass"` / `wifi scan` / `wifi off` | Wi-Fi |
| `net status` / `net renew` / `net off` | проводная сеть |
| `brightness 50` / `brightness +10` / `brightness -10` | яркость |
| `bt on` / `bt off` / `bt scan` / `bt pair MAC` | Bluetooth (вкл/выкл, поиск, пара) |
| `web https://...` | браузер в консоли (`w3m`) |
| `torrent "magnet:..."` | торрент (`aria2`) |
| `audio file.mp3` | аудио (`mpg123`) |
| `video file.png` | картинки в консоли (`cacaview`); видео: `apk add mpv` |
| `fonts` | шрифты (Terminus, Unifont, DejaVu) |
| `config` | показать конфиги |
| `clean` | очистить кэш/логи/tmp |
| `setup-repos` | обновить репозитории Alpine |

Конфиги: `/etc/advanced.conf`, `/root/.config/chessos-alpine.conf`.

## 🚀 Быстрый старт

```sh
qemu-system-x86_64 -m 512M -cdrom dist/chessos-combo.iso
```

Скачать: **[Releases](https://github.com/AmazingCoderA/TuxChessOS/releases/latest)**.

## 🏗️ Сборка

- `ci.yml` — быстрая проверка на каждый push.
- `release.yml` — полный билд по тэгу `v*` + публикация релиза.

```sh
# локально (Linux/WSL)
make -C chessos -j2
WORKDIR=/tmp/chessos-alpine-work bash alpine/build.sh alpine
WORKDIR=/tmp/chessos-alpine-work bash alpine/build.sh combo
```

## 🗂️ Структура

```text
chessos/                исходники ChessOS + твики
alpine/build.sh         сборка Alpine-образа
alpine/overlay/         конфиги и команды Alpine
assets/banner.svg       баннер README
.github/workflows/      CI / Release
```

## Благодарности

Оригинальная ОС: [O-Ayyad/ChessOS](https://github.com/O-Ayyad/ChessOS) (арт Paledoptera).  
Этот репо: твики, Alpine toolbox, combo ISO, CI/release.

---
<sub>Теги: ChessOS, hobby OS, x86_64 OS, bootable ISO, Alpine Linux, live ISO, BIOS boot, CSM, legacy boot, serial console, lightweight Linux, terminal OS, chess operating system, TuxChessOS, загрузочная флешка, шахматы ОС</sub>

# ChessOS Remix — две сборки

**English:** [README.md](README.md)

Два образа из исходников, собираются в GitHub Actions.

| Сборка | Что внутри | Размер (примерно) |
|---|---|---|
| **ChessOS (чистая)** | Оригинальный freestanding ChessOS + твики: тихий старт, быстрый бут, старый BIOS/разметки, serial console. Без Linux. | ~7 MB |
| **Alpine (тюнинг)** | Лёгкий Alpine Linux (terminal, auto-login root) с набором утилит. | ~163 MB |
| **Combo** | ChessOS + Alpine в одном hybrid ISO (меню: ChessOS / Alpine EN / Alpine RU). | ~170 MB |

> Рекомендованный RAM: **512 MB+** (`-m 512M`).

---

## Что изменено в ChessOS

- 🔇 **Тихий старт** — музыка выключена по умолчанию (`F2` или `/music` чтобы включить).
- ⚡ **Быстрый бут** — убрана пауза 7.5 с «PRESS ANY KEY».
- ⚡ **Быстрая загрузка ассетов** — перерисовка только изменённой области, а не всего кадра 1024×768.
- 🧩 **Старый BIOS** — fallback на CHS-загрузчик (`boot/stage1b.asm`), если нет INT 13h extensions.
- 🧩 **Разметки/разделы** — stage2 учитывает старт активного раздела MBR (грузится не только с `dd` по всему диску).
- 🖥️ **Видео fallback** — VBE 24bpp + E820/AH=88 fallback.
- 🧰 **Serial console** — COM1 115200 8N1, ring 0 (`/help`, `/music`, `/new`, `/menu`, …).

> ChessOS — legacy BIOS ОС: CSM/Legacy boot, Secure Boot выключить. UEFI-only без CSM — через VM.

---

## Что внутри Alpine (terminal mode)

- **Автосеть**: `eth0` получает DHCP при старте.
- **Мини-справка** после логина (EN/RU: меню загрузки или `lang ru` / `lang en`).
- **Команды (в PATH):**

| Команда | Что делает |
|---|---|
| `help` | мини-справка |
| `wifi "SSID" "pass"` / `wifi scan` / `wifi off` | Wi-Fi |
| `net status` / `net renew` / `net off` | проводная сеть |
| `brightness 50` / `brightness +10` / `brightness -10` | яркость |
| `bt on` / `bt off` / `bt scan` / `bt pair MAC` | Bluetooth (on/off = питание, оффлайн) |
| `web https://…` | браузер в консоли (`w3m`) |
| `torrent "magnet:…"` | торрент (`aria2`) |
| `audio file.mp3` | аудио (`mpg123`) |
| `video file.png` | картинки в консоли (`cacaview`); видео: `apk add mpv` |
| `fonts` | список шрифтов (Terminus, Unifont, DejaVu) |
| `config` | показать конфиги |
| `clean` | очистить кэш/логи/`/tmp` |
| `setup-repos` | обновить репозитории и базовые пакеты |

- **Конфиги:** `/etc/advanced.conf`, `/root/.config/chessos-alpine.conf`.

---

## Сборка

- `ci.yml` — быстрый чек на каждый push (ChessOS + shell syntax).
- `release.yml` — полный билд по тэгу `v*` (ChessOS + Alpine + Combo) и публикация в Release.

```sh
# локально (нужен Linux/WSL)
make -C chessos -j2
WORKDIR=/tmp/chessos-alpine-work bash alpine/build.sh alpine
WORKDIR=/tmp/chessos-alpine-work bash alpine/build.sh combo
```

```sh
# запуск в VM
qemu-system-x86_64 -m 512M -cdrom dist/chessos-combo.iso
```

---

## Структура

```
chessos/          исходники ChessOS + твики
alpine/build.sh   сборка Alpine-образа
alpine/overlay/   конфиги и команды Alpine
.github/workflows CI / Release
```

Credits: [O-Ayyad/ChessOS](https://github.com/O-Ayyad/ChessOS), art by Paledoptera.
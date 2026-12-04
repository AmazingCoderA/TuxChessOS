# ChessOS Remix — две изменённые сборки

**English version:** [README.md](README.md)

Две сборки, собранные из исходников с помощью GitHub Actions:

| Сборка | Что это |
|---|---|
| **1. ChessOS (чистая)** | Оригинальный freestanding ChessOS со всеми твиками: тихий старт, быстрая загрузка, поддержка старого BIOS и разметок, ring-0 serial console. Linux внутри нет. |
| **2. Combo** | Тот же изменённый ChessOS **плюс** крошечный Alpine Linux toolbox в одном hybrid ISO. Меню загрузки: ChessOS / Alpine (EN) / Alpine (RU). |

Рекомендуемый объём RAM: **512 MB или больше** (`-m 512M`). Больше RAM — обе сборки стартуют заметно быстрее.

---

## Что изменено в ChessOS (обе сборки)

- **Тихий старт по умолчанию** — музыка выключена при загрузке; включить её можно через `F2` или команду `/music`.
- **Быстрая загрузка** — старое 7.5-секундное ожидание «PRESS ANY KEY» убрано.
- **Быстрая загрузка ассетов** — прогресс-бар и BIOS-строки перерисовываются только в своей области вместо копирования всего кадрабуфера 1024×768 примерно 300 раз.
- **Поддержка старого BIOS** — если не работают INT 13h расширения, сектор 1 содержит небольшой CHS-only loader (`boot/stage1b.asm`), который читает настоящий stage 2 по геометрии с диска из INT 13h AH=08.
- **Разметки разделов** — stage 2 сканирует MBR и добавляет стартовый LBA активного раздела, поэтому образ грузится и в файл, и в сам раздел (не только через `dd` целиком на диск).
- **Fallback видео** — принимается 24 bpp 1024×768 в дополнение к 32 bpp; если E820 недоступен, карта памяти берётся fallback'ом через INT 15h AH=88.
- **Serial terminal** — COM1, 115200 8N1, ring 0. Те же команды, что и в экранном shell (`/help`, `/music`, `/new`, `/menu`, …):
  `qemu-system-x86_64 -m 512M -drive file=chessos-tweaked.img,format=raw -display none -serial stdio`

ChessOS — **legacy BIOS** ОС: используйте CSM/Legacy boot и отключите Secure Boot. На UEFI-only машинах без CSM нужен VM.

---

## Что внутри Alpine toolbox (combo-сборка)

Небольшой initramfs-based Alpine (~64 MB class image, terminal mode, auto-login как root):

- **Автосеть**: wired `eth0` получает DHCP при старте, команд не нужно.
- **Mini help** печатается один раз после логина — на английском или русском (boot menu entry или `lang ru` / `lang en`).
- **Preset-команды** (все в `PATH`):

  | Команда | Назначение |
  |---|---|
  | `help` | мини-справка |
  | `wifi "SSID" "pass"`, `wifi scan`, `wifi off` | настройка Wi-Fi |
  | `net status`, `net renew`, `net off` | состояние/обновление/выключение wired-сети |
  | `brightness 50`, `brightness +10`, `brightness -10` | яркость экрана |
  | `bt on`, `bt off`, `bt scan`, `bt pair MAC` | базовый Bluetooth preset (on/off — power toggle, оффлайн-модуль) |
  | `web https://…` | консольный браузер (`w3m`, HTTPS включён) |
  | `torrent "magnet:…"` | лёгкий торрент-загрузчик (`aria2`) |
  | `audio file.mp3` | консольная аудио (`mpg123`) |
  | `video file.png` | консольный просмотрщик изображений (`cacaview`); для видео: `apk add mpv` |
  | `fonts` | список предустановленных шрифтов (Terminus, Unifont, DejaVu) |
  | `config` | показать advanced/fine-tuning конфиги |
  | `clean` | очистить apk cache, логи и `/tmp` |
  | `setup-repos` | обновить репозитории и базовые пакеты |

- **Репозитории** пишутся при сборке из версии Alpine:
  ```sh
  ver=$(cut -d. -f1,2 /etc/alpine-release)
  echo "https://alpinelinux.org/v${ver}/main" > /etc/apk/repositories
  echo "https://alpinelinux.org/v${ver}/community" >> /etc/apk/repositories
  apk update && apk add --no-cache bash curl ca-certificates gcompat libstdc++
  ```
- **Advanced config**: `/etc/advanced.conf` и `/root/.config/chessos-alpine.conf` хранят переменные fine-tuning (имена интерфейсов, каталог загрузок, браузер, video output, язык, пресеты яркости).

---

## Сборка

### На GitHub (рекомендуется — без тяжёлых локальных файлов)

- `ci.yml` — при каждом push/PR: быстрая сборка ChessOS + проверка шел-скриптов. Быстро, без скачивания Alpine.
- `release.yml` — при тэге `v*` (или ручный запуск с **full build**): собирает ChessOS, Alpine и combo ISO, кэширует базовый rootfs Alpine между запусками, публикует всё в GitHub Release вместе с `SHA256SUMS`.

Тэг и push для релиза:
```sh
git tag v1.0.0 && git push origin v1.0.0
```

### Локально (опционально, нужен свободный диск)

```sh
make -C chessos -j2                       # chessos/chessos.img + chessos.iso
WORKDIR=/tmp/chessos-alpine-work \
  bash alpine/build.sh alpine             # Alpine-only ISO
WORKDIR=/tmp/chessos-alpine-work \
  bash alpine/build.sh combo              # ChessOS + Alpine boot menu
```

Boot combo ISO в VM с запасом RAM:
```sh
qemu-system-x86_64 -m 512M -cdrom dist/chessos-combo.iso
```

---

## Структура

```
chessos/                 исходники ChessOS + наши твики
alpine/build.sh          apk-based builder образа Alpine (кэшируемый rootfs)
alpine/overlay/          конфиги, presets и команды для Alpine
.github/workflows/ci.yml быстрая проверка при каждом push
.github/workflows/release.yml полная сборка + релиз при тэгах
```

---

## Благодарности

Оригинальная ОС: [O-Ayyad/ChessOS](https://github.com/O-Ayyad/ChessOS), арт Paledoptera, MIDI в списке upstream.

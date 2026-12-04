## ChessOS Remix v0.1.3

Three builds, same tweaks:

| Build | What it is | Size |
|---|---|---|
| **chessos-tweaked** (`.img`/`.iso`) | Pure ChessOS: silent start, original 7.5s boot wait, old-BIOS/partition/VBE fixes, serial console, hardened PS/2. No Linux. | ~7 MB |
| **alpine-tweaked.iso** | Tiny Alpine Linux toolbox (terminal, auto-login). | ~163 MB |
| **chessos-combo.iso** | Both in one ISO: boot menu → ChessOS / Alpine (EN) / Alpine (RU). | ~170 MB |

**Quick notes**
- 🔇 Music off by default (`F2` or `/music`)
- ⏱ Original 7.5s boot wait restored (quick boot-hang fix) + faster asset loading
- 🧰 Alpine tools: `help`, `wifi`, `net`, `brightness`, `bt` (on/off/scan/pair), `web`, `torrent`, `audio`, `video`, `fonts`, `config`, `clean`
- Recommended RAM: **512 MB+**. Legacy BIOS / CSM (Secure Boot off).

Full details: [README.md](https://github.com/AmazingCoderA/TuxChessOS/blob/main/README.md) · [README.ru.md](https://github.com/AmazingCoderA/TuxChessOS/blob/main/README.ru.md)

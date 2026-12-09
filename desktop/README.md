# ChessOS — Desktop (Java) variant

Minimal, fullscreen-capable, pure-Java chess. Same **verified `ChessEngine`**
as the Android app: complete legal move generation (check / checkmate /
stalemate, castling, en-passant, promotion→Q, FEN), **alpha-beta AI**,
piece-square tables. **No external dependencies, no image assets.**

**Verified on JVM:** perft(4) `197281`, Kiwipete perft(3) `97862`,
checkmate/stalemate/en-passant/promotion/castling + checkmate-solve.
Android variant in `../android/`. Bare-metal + combo in `../chessos/`, `../alpine/`.

## Requirements
JRE 17+ (JDK for building / packaging). **Windows / Linux / macOS / Android
(any place a JVM runs).**

## Run from source
```bash
javac -d classes src/main/java/com/tuxchessos/*.java
java  -cp classes com.tuxchessos.ChessSwing
```

## Universal JAR (Windows + Linux + macOS + any JVM + Android-desktop)
```bash
javac -d classes src/main/java/com/tuxchessos/*.java
jar  cfe dist/chessos-java.jar com.tuxchessos.ChessSwing -C classes .
java -jar dist/chessos-java.jar            # fullscreen: java -jar dist/chessos-java.jar -f
```

## Native packages (jpackage, per-OS)
```bash
jpackage --type app-image --name ChessOS --input dist \
    --main-jar chessos-java.jar --main-class com.tuxchessos.ChessSwing \
    --vendor ChessOS --app-version 0.1.0 --dest dist/windows   # app-image
```
- **Windows x64:** `dist/windows/ChessOS/ChessOS.exe` (app-image). Single-file
  `msi`/`exe` installer needs WiX Toolset; app-image needs nothing extra.
- **Linux:** `--type app-image` (or `deb`/`rpm`); `--dest dist/linux`.
- **macOS:** `--type app-image` / `dmg` / `pkg`; `--dest dist/mac`. (Must run
  on macOS; cannot cross-build here.)
- Single self-contained artifact per OS; resulting app bundles a runtime
  (larger than 21 KB JAR, still no game assets; small by app standards).

## Controls
- **Mouse:** click-click select/move; right-click cancel; legal targets shown.
- **Keyboard:** arrows + Enter/Space + Esc + F5/N new + V vs-computer + F
  flip + H hints.
- Fullscreen `-f` / `--fullscreen` or `-Dchessos.fullscreen=true`.
- `vsComputer`, `humanColor`, `aiDepth`, `flip` on `ChessSwing`.

## Released artifacts
`desktop-v0.1.0`: `chessos-java.jar`, `ChessOS-windows-x64-app-image.zip`
(`ChessOS.exe` + bundled runtime), `ChessOS-linux-x64-app-image.tar.gz`
(when built on Linux), plus `Mac-*.dmg` instructions. See GitHub releases.

# ChessOS — Android variant

A minimal, fullscreen, **single-activity Android chess app**. Built as a clean
sidestep around the bare-metal ChessOS boot/keyboard problems: Android already
provides working **touch, keyboard, mouse, USB OTG, Bluetooth, screen,
drivers, boot**, and apps run on any device instead of raw BIOS hardware.

## What it has

- **Correct full chess** (`ChessEngine.java`, pure Java, no external libs):
  - legal move generation; **check / checkmate / stalemate**;
  - **castling** (king- + queen-side, rights, safety);
  - **en-passant**; **promotion**; halfmove/fullmove; FEN import;
  - **alpha-beta AI** + move ordering + piece-square tables;
  - **Verified** on JVM: perft(4) `197281`, Kiwipete perft(3) `97862`,
    checkmate/stalemate/en-passant/promotion/castling, plus a checkmate solve.
- **Fullscreen pretty board** (`ChessView.java`):
  - Unicode pieces (**no image assets** → tiny size); checkerboard;
  - highlights: selection, legal targets (incl. captures), check, last move;
  - **touch + click + keyboard + mouse**; square cursor;
  - arrows + Enter/Space + Esc + **F5**/**N** new + **V** vs-computer +
    **F** flip + **H** hints; fullscreen insets.
- **Modes:** vs computer (async AI, **promotion→Q**, no UI blocking) or
  two players; `aiDepth` (3); human color; `flip`.
- **Minimal footprint:** no assets, no resources, no dependencies,
  `minifyEnabled` + `shrinkResources`, `minSdk 21`. Just a handful of Java
  files. (Estimated release APK on the order of a few hundred KB; exact number
  requires a build.)

## Build

Requires JDK 17 + Android SDK + Gradle (network for plugins):

```bash
cd android
gradle :app:assembleRelease      # or ./gradlew once you generate the wrapper
# output: app/build/outputs/apk/release/app-release.apk
```

Then `adb install app-release.apk`. To build tiny: `minifyEnabled` +
`shrinkResources` are already on for release. `shrinkResources` needs no
resources kept since none are shipped.

## Testing the engine without Android

```bash
javac -d /tmp/c app/src/main/java/com/tuxchessos/ChessEngine.java \
         app/src/test/java/com/tuxchessos/ChessEngineCheck.java
java   -cp /tmp/c com.tuxchessos.ChessEngineCheck
```

## Relation to ChessOS

This is an additional **Android variant** in `android/`. The original
bare-metal `chessos/`, `alpine/` combo, releases and tweaks are untouched.
Rules rendering here uses Unicode instead of ChessOS's own rendered pieces to
keep size down; the AI is a compact port of ChessOS-style search, not a drop-in
of every ChessOS extra (characters, music, opening book, serial, etc.).

## Honest status

- **Engine logic: verified** (exact perft + scenario tests on a JVM).
- **Android app: source-complete but not built here** — no Android SDK in this
  environment; needs `gradle :app:assembleRelease` + a device/emulator test.
- **No claims of real-device testing.**

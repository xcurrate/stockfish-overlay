# AGENTS.md

Repository-specific notes for coding agents.

## What this is

Android app "Stockfish Overlay": a floating chess board + Stockfish analysis
window drawn over other apps. Pure platform Android (no AndroidX UI libs) plus
`com.github.bhlangonijr:chesslib` for move legality.

## Build

```bash
./gradlew :app:assembleDebug
```

- Toolchain: Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24, JDK 17+ (verified with JDK 21),
  compileSdk/targetSdk 34, minSdk 26.
- `local.properties` must point `sdk.dir` at an Android SDK with platform 34 and
  build-tools 34.0.0. It is gitignored.
- APK output: `app/build/outputs/apk/debug/app-debug.apk`. A prebuilt, installable
  copy is committed at `dist/StockfishOverlay-arm64-debug.apk`.

## Engine packaging (do not break this)

- Stockfish must live at `app/src/main/jniLibs/<abi>/libstockfish.so` (raw ELF
  executable renamed to `lib*.so`). It is executed from `applicationInfo.nativeLibraryDir`.
- Android 10+ forbids executing writable files (W^X), so do NOT copy the engine to
  filesDir/cache and exec it. Use nativeLibraryDir only.
- `app/build.gradle` sets `useLegacyPackaging = true` (=> `extractNativeLibs=true`,
  file is extracted at install) and `keepDebugSymbols += '**/libstockfish.so'`
  (=> AGP's strip task leaves the binary intact). Keep both.
- A Stockfish 11 arm64 binary IS committed at
  `app/src/main/jniLibs/arm64-v8a/libstockfish.so`. GPLv3 Corresponding Source
  (official `sf_11` tarball + build recipe + license) is in `third_party/stockfish/`.
  `tools/install-stockfish.sh` replaces it with a different engine if needed.
- The engine was cross-compiled with NDK r26.1.10909125. Rebuild recipe:
  `third_party/stockfish/build_stockfish_android.sh` (adds a TLS alignment shim).

## Architecture

- `FloatingWindowService` is a foreground service (`specialUse` type on API 34+)
  that owns the `WindowManager` overlay and the `UciEngine`.
- `UciEngine` runs the engine as a subprocess and speaks UCI over stdin/stdout.
  Callbacks arrive on a reader thread.
- Analysis is serialized: `analyzeNow()` sets `pendingAnalyze` and sends `stop`
  if a search is running; the new `go` is issued from `onBestMove`.
- `ChessBoardView` renders a chesslib `Board` with Unicode glyphs and validates
  moves through `board.legalMoves()`. It also draws a best-move arrow via
  `setBestMove(from, to)`; the arrow is cleared on any position change.
- `FloatingWindowService` records `analyzedFen` when it sends `go` and only draws
  the best-move arrow if that FEN still matches the board (guards stale bestmove).
- Overlay uses `FLAG_NOT_FOCUSABLE` deliberately: there is no text input inside the
  overlay. FEN comes in via clipboard (paste/copy buttons), so no IME is needed.

## Conventions

- UI strings are in Indonesian (see `res/values/strings.xml`).
- No new dependencies unless necessary; keep the app pure-platform.

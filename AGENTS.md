# AGENTS.md

Repository-specific notes for coding agents.

## What this is

Android app "Stockfish Overlay": a floating chess board + Stockfish analysis
window drawn over other apps. Pure platform Android (no AndroidX UI libs) plus
`com.github.bhlangonijr:chesslib` for move legality.

## Build

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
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

- `FloatingWindowService` is a foreground service (`specialUse` normally,
  `specialUse|mediaProjection` while scanning) that owns the `WindowManager`
  overlay and the `UciEngine`.
- `UciEngine` runs the engine as a subprocess and speaks UCI over stdin/stdout.
  Callbacks arrive on a reader thread.
- Analysis is serialized: `analyzeNow()` sets `pendingAnalyze` and sends `stop`
  if a search is running; the new `go` is issued from `onBestMove`.
- `ChessBoardView` renders a chesslib `Board` with Unicode glyphs and validates
  moves through `board.legalMoves()`. It also draws a best-move arrow via
  `setBestMove(from, to)`; the arrow is cleared on any position change.
- `FloatingWindowService` records `analyzedFen` when it sends `go` and only draws
  the best-move arrow if that FEN still matches the board (guards stale bestmove).
- Screen scan flow (`scan/`):
  - `ScreenCapturePermissionActivity` is transparent and lives in a separate task
    (`taskAffinity=com.openhands.stockfishoverlay.scan`). It requests MediaProjection
    consent and passes resultCode/data to the service.
  - The service hides the overlay, starts the `mediaProjection` FGS type, waits 1s
    for the source app to redraw, captures one frame via `ScreenCapture`, and launches
    `BoardCropActivity` with `NEW_TASK|MULTIPLE_TASK`.
  - `CropOverlayView` exposes four draggable corners; `BoardCropActivity` warps them
    to a 1024x1024 bitmap with `Matrix.setPolyToPoly`.
  - `BoardSetupView` + `PositionEditorActivity` are a manual digitizer. The captured
    image is only a reference; the 64-square array is the source of truth. `FenBuilder`
    builds/validates the FEN including side to move, castling rights, and en passant.
    Castling rights are dropped unless the king and rook are on their home squares.
  - The editor sends `ACTION_SET_FEN`; the service restores the overlay and analyzes.
    Cancel sends `ACTION_SCAN_CANCELLED`. A 5-minute service timeout restores the
    overlay if the flow is abandoned.
  - Scanner activities use `configChanges` and a distinct task affinity so they do
    not bring the main app task to the front, which would break screen capture.
  - Piece recognition is manual on purpose; no ML/TFLite model is bundled. Do not
    claim automatic piece detection.
- `FenBuilderTest` covers initial/empty placement, castling sanitization, en passant
  normalization, and validation.
- Overlay uses `FLAG_NOT_FOCUSABLE` deliberately: there is no text input inside the
  overlay. FEN comes in via clipboard (paste/copy buttons) or the separate scan
  editor activity, so no IME is needed in the overlay.

## Conventions

- UI strings are in Indonesian (see `res/values/strings.xml`).
- No new dependencies unless necessary; keep the app pure-platform. JUnit is
  test-only; the runtime remains platform + chesslib.

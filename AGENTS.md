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
- Undo/redo is snapshot-based, not chesslib move history, so it also reverts
  scan/paste/reset changes. `FloatingWindowService` keeps up to 200 FEN snapshots;
  `BoardSetupView` keeps up to 100 square/uncertain snapshots. New changes clear
  the redo stack.
- `FloatingWindowService` records `analyzedFen` when it sends `go` and only draws
  the best-move arrow if that FEN still matches the board (guards stale bestmove).
- Screen scan flow (`scan/`):
  - `ScreenCapturePermissionActivity` is transparent and lives in a separate task
    (`taskAffinity=com.openhands.stockfishoverlay.scan`). It requests MediaProjection
    consent and passes resultCode/data to the service.
  - **Full scan** (`Scan papan`): the service hides the overlay, starts the
    `mediaProjection` FGS type, waits for the source app to redraw, captures one frame
    via `ScreenCapture`, and launches `BoardCropActivity` with `NEW_TASK|MULTIPLE_TASK`.
  - `CropOverlayView` exposes four draggable corners; `BoardCropActivity` warps them
    to a 1024x1024 bitmap with `BoardWarp` (`Matrix.setPolyToPoly`). Normalized
    corners are saved in `Prefs.scanCorners` for later quick scans.
  - **Quick scan** (`Scan cepat`): after the first calibration, the service keeps a
    `ScreenCaptureSession` (persistent MediaProjection + ImageReader) alive. Each
    quick scan hides the overlay briefly, grabs a fresh frame, warps with the saved
    corners, recognizes pieces, and applies the FEN. Consent is requested once per
    session, not per scan.
  - `PieceRecognizer` runs `assets/chess_pieces.tflite` (13 classes: empty + wPNBRQK
    + bp nbrqk). It crops 64 squares from the 1024x1024 warped board, resizes to
    64x64, and averages softmax confidence. Low confidence, invalid FEN, or
    `FenBuilder.validate` errors fall back to the editor with the recognized board
    pre-filled and uncertain squares marked.
  - `BoardSetupView` + `PositionEditorActivity` are the correction editor. The captured
    image is only a reference; the 64-square array is the source of truth and is
    always white-bottom (FEN order). The rotate button only changes the display;
    `cellRect`/`cellAt` map display coordinates back to FEN indices. `FenBuilder`
    builds/validates the FEN including side to move, castling rights, en passant,
    king counts, piece/pawn counts, and adjacent kings. Castling rights are dropped
    unless the king and rook are on their home squares.
  - The editor sends `ACTION_SET_FEN`; the service restores the overlay and analyzes.
    Cancel sends `ACTION_SCAN_CANCELLED`. A 5-minute service timeout restores the
    overlay if the flow is abandoned.
  - Scanner activities use `configChanges` and a distinct task affinity so they do
    not bring the main app task to the front, which would break screen capture.
  - The model assumes the source board is white-bottom. For black-bottom apps the
    user corrects in the editor; do not claim automatic black-bottom detection.
- `FenBuilderTest` covers initial/empty placement, castling sanitization, en passant
  normalization, validation, and adjacent kings.
- Overlay uses `FLAG_NOT_FOCUSABLE` deliberately: there is no text input inside the
  overlay. FEN comes in via clipboard (paste/copy buttons) or the separate scan
  editor activity, so no IME is needed in the overlay.

## Piece classifier

- Runtime dependency: `org.tensorflow:tensorflow-lite:2.16.1` (arm64-only via
  `abiFilters`). The model is `app/src/main/assets/chess_pieces.tflite`; `noCompress`
  keeps it mmap-able.
- Train with `tools/train_piece_classifier.py`. It needs a pieces directory with
  Lichess-style `<set>/<color><ROLE>.svg` files and/or chess.com-style
  `<set>/<color><ROLE>.png` files. Example:
  ```bash
  python tools/train_piece_classifier.py \
    --pieces-dir /tmp/chess_pieces --out /tmp/chess_final.tflite \
    --train-per-class 1000 --val-per-class 200 --test-per-class 200 \
    --epochs 30 --batch 128 --sample-dir /tmp/chess_samples_final
  cp /tmp/chess_final.tflite app/src/main/assets/chess_pieces.tflite
  ```
  The script loads SVG via cairosvg and PNG via Pillow, skips incomplete styles,
  and prints held-out-style accuracy plus a TFLite accuracy check.
- Current model: 65 train styles (Lichess + chess.com), 3 held-out Lichess styles.
  Per-style TFLite accuracy on common styles (neo, classic, wood, cburnett) is ~1.0;
  the stylized held-out styles are lower (staunty ~0.96, anarcandy ~0.82, horsey
  ~0.43), so the editor fallback matters for unusual piece art. If a user's app uses
  a very different style, add that style to the training set and retrain.
- Model input is `[1,64,64,3]` float32, output `[1,13]` softmax. The 1024 board
  crop gives 128px squares; the model's central crop/resize matches training.

## Conventions

- UI strings are in Indonesian (see `res/values/strings.xml`).
- Keep new dependencies minimal. Runtime: platform + chesslib + TFLite. JUnit is
  test-only.

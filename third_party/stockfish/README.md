# Stockfish 11 (bundled engine)

The APK built from this repository bundles a Stockfish engine binary:

| Item | Value |
|---|---|
| Engine | Stockfish 11 (`sf_11`) |
| File in app | `app/src/main/jniLibs/arm64-v8a/libstockfish.so` |
| ABI | arm64-v8a (aarch64, static, stripped) |
| Size | 1,705,624 bytes |
| SHA-256 | `11e51a387ffaf4ea302881a5104ce0732b612fc86c3d29cd099b70ac5fa343a7` |
| License | GNU GPL v3 (see `COPYING`) |

## Why Stockfish 11

Stockfish 11 is pre-NNUE: the binary is ~1.7 MB and needs no external network file.
Newer releases embed a large NNUE network (tens of MB). SF 11 is ~3400 Elo, which
is far more than enough for on-device analysis.

## How it was built

Built with the Android NDK **r26.1.10909125** (API 26) using
`build_stockfish_android.sh` in this directory. The script adds a tiny TLS
alignment shim (`android_tls_align.cpp`) so the binary's `PT_TLS` segment is
64-byte aligned, which Android's arm64 loader requires. It also links with
`-Wl,-z,max-page-size=16384` (16 KB page alignment).

```bash
export ANDROID_NDK_HOME=/path/to/ndk/26.1.10909125
bash build_stockfish_android.sh /tmp/libstockfish.so arm64-v8a
```

Verified locally by running the built binary under `qemu-aarch64`: it answers
`uciok` / `readyok`, emits `info depth ... score cp ... pv ...`, and returns a
`bestmove`.

## GPLv3 / Corresponding Source

Stockfish is licensed under GPLv3. This directory contains the Corresponding
Source needed to rebuild the bundled binary:

- `source/Stockfish-sf_11.tar.gz` — unmodified official Stockfish 11 source
  (from `github.com/official-stockfish/Stockfish`, tag `sf_11`)
- `build_stockfish_android.sh` — exact build recipe (adds only the TLS shim)
- `COPYING` — GPLv3 license text

Upstream build recipe: <https://github.com/cabinroomstudio/stockfish-android-build>

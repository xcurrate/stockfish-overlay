#!/usr/bin/env bash
#
# Install an Android Stockfish binary into the app's jniLibs so it is packaged
# and executed from nativeLibraryDir (required on Android 10+ due to W^X).
#
# Usage:
#   tools/install-stockfish.sh /path/to/stockfish-binary [abi]
#   tools/install-stockfish.sh /path/to/app.apk            [abi]
#
# abi defaults to arm64-v8a. The destination is always named libstockfish.so.
set -euo pipefail

src="${1:-}"
abi="${2:-arm64-v8a}"

if [[ -z "$src" ]]; then
  cat <<'EOF'
Usage: tools/install-stockfish.sh <binary-or-apk> [abi]

Examples:
  tools/install-stockfish.sh ~/Downloads/stockfish arm64-v8a
  tools/install-stockfish.sh ~/Downloads/DroidFish.apk arm64-v8a

The file is copied to app/src/main/jniLibs/<abi>/libstockfish.so.
The binary must be built for Android (ELF, aarch64 for arm64-v8a).
EOF
  exit 1
fi

if [[ ! -f "$src" ]]; then
  echo "error: '$src' not found" >&2
  exit 1
fi

root="$(cd "$(dirname "$0")/.." && pwd)"
dest_dir="$root/app/src/main/jniLibs/$abi"
dest="$dest_dir/libstockfish.so"
mkdir -p "$dest_dir"

tmp=""
cleanup() {
  if [[ -n "$tmp" ]]; then
    rm -rf "$tmp"
  fi
}
trap cleanup EXIT

if [[ "$src" == *.apk || "$src" == *.zip ]]; then
  tmp="$(mktemp -d)"
  echo "Extracting native libs for $abi from $(basename "$src")..."
  unzip -o -q "$src" "lib/$abi/*" -d "$tmp" || true
  candidate="$(find "$tmp/lib/$abi" -type f -name 'libstockfish.so' 2>/dev/null | head -1)"
  if [[ -z "$candidate" ]]; then
    candidate="$(find "$tmp/lib/$abi" -type f -name '*.so' 2>/dev/null | head -1)"
  fi
  if [[ -z "$candidate" ]]; then
    echo "error: no native lib for $abi found inside archive" >&2
    exit 1
  fi
  cp "$candidate" "$dest"
else
  cp "$src" "$dest"
fi

chmod +x "$dest"

echo "Installed: $dest"
if command -v file >/dev/null 2>&1; then
  file "$dest"
fi
echo
echo "Now rebuild:  ./gradlew :app:assembleDebug"

#!/usr/bin/env bash
set -euo pipefail

# Build DeepKey APKs (debug by default, or pass "release") and copy split
# per-ABI outputs into dist/.
#
# Usage:
#   tools/build-apk.sh          # debug split APKs
#   tools/build-apk.sh release  # signed release split APKs + signature verify

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

MODE="${1:-debug}"
if [[ "$MODE" != "debug" && "$MODE" != "release" ]]; then
  echo "Usage: $0 [debug|release]" >&2
  exit 1
fi

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -n "$SDK_ROOT" ]]; then
  export ANDROID_HOME="$SDK_ROOT"
  export ANDROID_SDK_ROOT="$SDK_ROOT"
fi

VERSION_NAME="$(sed -nE 's/^[[:space:]]*appVersionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' gradle/libs.versions.toml | head -n 1)"
VERSION_NAME="${VERSION_NAME:-0.0.0}"

mkdir -p dist

if [[ "$MODE" == "debug" ]]; then
  ./gradlew :app:assembleDebug --console=plain
  for abi in arm64-v8a x86_64; do
    src="app/build/outputs/apk/debug/app-${abi}-debug.apk"
    dst="dist/deepkey-${abi}-debug.apk"
    cp "$src" "$dst"
    printf 'APK: %s\n' "$ROOT/$dst"
  done
  exit 0
fi

./gradlew :app:assembleRelease --console=plain

APKSIGNER=""
if [[ -n "$SDK_ROOT" && -d "$SDK_ROOT/build-tools" ]]; then
  latest_bt="$(ls -1 "$SDK_ROOT/build-tools" | sort -V | tail -n 1)"
  for cand in "$SDK_ROOT/build-tools/$latest_bt/apksigner" "$SDK_ROOT/build-tools/$latest_bt/apksigner.bat"; do
    if [[ -x "$cand" || -f "$cand" ]]; then
      APKSIGNER="$cand"
      break
    fi
  done
fi

if [[ -z "$APKSIGNER" ]]; then
  echo "apksigner not found under \$ANDROID_HOME/build-tools; cannot verify release signature." >&2
  exit 1
fi

for abi in arm64-v8a x86_64; do
  src="app/build/outputs/apk/release/app-${abi}-release.apk"
  if [[ ! -f "$src" ]]; then
    echo "Signed release APK not found: $src" >&2
    echo "Configure keystore.properties (see keystore.properties.example) or DEEPKEY_STORE_* env vars." >&2
    exit 1
  fi
  dst="dist/deepkey-v${VERSION_NAME}-${abi}-release.apk"
  cp "$src" "$dst"
  "$APKSIGNER" verify --print-certs "$dst"
  printf 'APK: %s\n' "$ROOT/$dst"
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$dst"
  fi
done

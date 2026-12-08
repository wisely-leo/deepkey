#!/usr/bin/env bash
# Builds libdeepkey_rime.so (rime_jni.cc + rime_bridge.cc over a static
# librime, yaml-cpp, leveldb, marisa-trie, OpenCC and Boost headers) for the
# ABIs the app ships, and copies it into app/src/main/jniLibs/.
#
# Adapted from wasi-master/wmkeyboard native/librime-jni/build.sh (MIT).
# Auto-discovers NDK and CMake/Ninja under ANDROID_HOME (or ANDROID_SDK_ROOT)
# when ANDROID_NDK / PATH are not explicitly set.
#
#   DEEPKEY_ABIS="arm64-v8a x86_64" tools/rime/build-android.sh
set -euo pipefail

RIME_TAG=1.17.0
RIME_COMMIT=33e78140250125871856cdc5b42ddc6a5fcd3cd4
# The dependencies are librime's own submodules at the commits it pins.
DEPS="leveldb:99b3c03b3284f5886f9ef9a4ef703d57373e61be
marisa-trie:3e87d53b78e15f2f43783d5e376561a8c9722051
opencc:556ed22496d650bd0b13b6c163be9814637970ae
yaml-cpp:2f86d13775d119edbb69af52e5f566fd65c6953b"
BOOST_VERSION=1.92.0
BOOST_SHA256=9bed76128d4e46755dbe818487788c6fceb6f72b378f4daa49b7e1e600d9088d

HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
SOURCE_DIR=$(cd "$REPO/native/rime" && pwd)
OUT=${RIME_OUT:-$REPO/app/src/main/jniLibs}
CACHE=${RIME_CACHE:-$REPO/.research/rime-cache}

# Read minSdk from the version catalog so native ANDROID_PLATFORM stays aligned.
MIN_SDK=$(sed -nE 's/^[[:space:]]*minSdk[[:space:]]*=[[:space:]]*"([0-9]+)".*/\1/p' \
    "$REPO/gradle/libs.versions.toml" | head -n 1)
MIN_SDK=${MIN_SDK:-28}

SDK_ROOT=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
NDK=${ANDROID_NDK:-${ANDROID_NDK_HOME:-}}
if [ -z "$NDK" ] && [ -n "$SDK_ROOT" ] && [ -d "$SDK_ROOT/ndk" ]; then
    latest_ndk=$(ls -1 "$SDK_ROOT/ndk" | sort -V | tail -n 1)
    if [ -n "$latest_ndk" ]; then
        NDK="$SDK_ROOT/ndk/$latest_ndk"
    fi
fi
[ -n "$NDK" ] && [ -f "$NDK/build/cmake/android.toolchain.cmake" ] || {
    echo "Android NDK not found. Install NDK (r27+) in ANDROID_HOME/ndk or set ANDROID_NDK." >&2
    exit 1
}
NDK=$(cd "$NDK" && pwd -P)

# Auto-discover Android SDK CMake/Ninja when not already on PATH.
if { ! command -v cmake >/dev/null 2>&1 || ! command -v ninja >/dev/null 2>&1; } \
    && [ -n "$SDK_ROOT" ] && [ -d "$SDK_ROOT/cmake" ]; then
    latest_cmake=$(ls -1 "$SDK_ROOT/cmake" | sort -V | tail -n 1)
    if [ -n "$latest_cmake" ] && [ -d "$SDK_ROOT/cmake/$latest_cmake/bin" ]; then
        export PATH="$SDK_ROOT/cmake/$latest_cmake/bin:$PATH"
    fi
fi
command -v cmake >/dev/null 2>&1 || { echo "cmake not found on PATH or in ANDROID_HOME/cmake" >&2; exit 1; }
command -v ninja >/dev/null 2>&1 || { echo "ninja not found on PATH or in ANDROID_HOME/cmake" >&2; exit 1; }

BIN=""
for cand in "$NDK"/toolchains/llvm/prebuilt/*/bin; do
    if [ -d "$cand" ]; then
        BIN="$cand"
        break
    fi
done
[ -n "$BIN" ] || { echo "Could not locate LLVM prebuilt bin directory under $NDK" >&2; exit 1; }

mkdir -p "$CACHE"
WORK=$(cd "$(mktemp -d)" && pwd -P)
trap 'rm -rf "$WORK"' EXIT

# CMake and Ninja are Windows binaries here; give them D:/... style paths.
winpath() {
    if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf '%s' "$1"; fi
}

retry() {
    local n
    for n in 1 2 3 4 5; do
        "$@" && return 0
        echo "attempt $n failed, retrying in $((n * 30)) s: $*" >&2
        sleep $((n * 30))
    done
    return 1
}
fresh_clone() {  # dir, then git clone arguments
    local dir=$1; shift
    rm -rf "$dir" && git clone "$@" "$dir"
}
submodules() {  # librime checkout
    git -C "$1" submodule update --init --depth 1 deps/leveldb deps/marisa-trie deps/opencc deps/yaml-cpp
}
sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }

SRC=${RIME_SRC:-$CACHE/librime}
if [ ! -d "$SRC/.git" ]; then
    retry fresh_clone "$SRC" --quiet --depth 1 --branch "$RIME_TAG" https://github.com/rime/librime
    retry submodules "$SRC"
fi
got=$(git -C "$SRC" rev-parse HEAD)
[ "$got" = "$RIME_COMMIT" ] || { echo "librime is at $got, expected $RIME_COMMIT" >&2; exit 1; }
while IFS=: read -r dep commit; do
    got=$(git -C "$SRC/deps/$dep" rev-parse HEAD)
    [ "$got" = "$commit" ] || { echo "deps/$dep is at $got, expected $commit" >&2; exit 1; }
done <<< "$DEPS"

BOOST=${BOOST_SRC:-$CACHE/boost-$BOOST_VERSION}
if [ ! -f "$BOOST/libs/config/include/boost/config.hpp" ]; then
    tarball=$WORK/boost-$BOOST_VERSION-cmake.tar.xz
    retry curl -fsSL -o "$tarball" \
        "https://github.com/boostorg/boost/releases/download/boost-$BOOST_VERSION/boost-$BOOST_VERSION-cmake.tar.xz"
    [ "$(sha256 "$tarball")" = "$BOOST_SHA256" ] || { echo "Boost tarball checksum mismatch" >&2; exit 1; }
    tar -xf "$tarball" -C "$CACHE"
    rm "$tarball"
fi

# Keep build-machine paths out of the library. clang takes the last matching
# map, so the work directory comes first.
MAP_FLAGS=(
    "-ffile-prefix-map=$(winpath "$WORK")=build"
    "-ffile-prefix-map=$(winpath "$SRC")=librime"
    "-ffile-prefix-map=$(winpath "$BOOST")=boost"
    "-ffile-prefix-map=$(winpath "$SOURCE_DIR")=."
    "-ffile-prefix-map=$(winpath "$NDK")=ndk"
)
MAP="${MAP_FLAGS[*]}"

echo "Using NDK=$NDK | ANDROID_PLATFORM=android-$MIN_SDK | $(cmake --version | head -n 1)"

build() {
    local abi=$1
    local out=$WORK/build-$abi
    # CMAKE_POLICY_VERSION_MINIMUM=3.5 keeps CMake 4.x compatible with older
    # cmake_minimum_required() declarations inside librime's pinned submodules.
    cmake -S "$(winpath "$SOURCE_DIR")" -B "$(winpath "$out")" -G Ninja \
        -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
        -DCMAKE_TOOLCHAIN_FILE="$(winpath "$NDK")/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$MIN_SDK" -DANDROID_STL=c++_static \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_C_FLAGS="$MAP" -DCMAKE_CXX_FLAGS="$MAP" \
        -DRIME_SRC="$(winpath "$SRC")" -DBOOST_SRC="$(winpath "$BOOST")" \
        -DRIME_VERSION="$RIME_TAG" > "$out.log" 2>&1 \
        || { tail -30 "$out.log"; exit 1; }
    cmake --build "$(winpath "$out")" --target deepkey_rime >> "$out.log" 2>&1 \
        || { tail -40 "$out.log"; exit 1; }
    local dest=$OUT/$abi
    mkdir -p "$dest"
    "$BIN/llvm-strip" --strip-unneeded \
        -o "$(winpath "$dest/libdeepkey_rime.so")" \
        "$(winpath "$out/libdeepkey_rime.so")"
    echo "$abi libdeepkey_rime.so: $(wc -c < "$dest/libdeepkey_rime.so") bytes"
}

wanted() { case " ${DEEPKEY_ABIS:-arm64-v8a x86_64} " in *" $1 "*) return 0 ;; *) return 1 ;; esac; }

for abi in arm64-v8a x86_64; do
    if wanted "$abi"; then build "$abi"; fi
done

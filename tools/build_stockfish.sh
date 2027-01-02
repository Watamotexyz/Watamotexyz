#!/bin/bash
# Builds the chess engine for the phones: third_party/stockfish -> app/src/main/jniLibs
#   ANDROID_NDK=/path/to/ndk/27.2.12479018 tools/build_stockfish.sh [folder]
# With "host" instead of a folder, builds it for this computer in core/build/stockfish, for the tests.
set -e
cd "$(dirname "$0")/.."
archive=third_party/stockfish/stockfish_11.orig.tar.gz
echo "c6f2a8287d60c8ffa181d86ce6c398a0f1d3f037c096a68c51cf3f60635806b2  $archive" | sha256sum -c --quiet
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tar -xzf "$archive" -C "$work"
src=$(echo "$work"/stockfish-*/src)

# The same choices as in its Makefile, without -pedantic.
common="-std=c++11 -O3 -DNDEBUG -fno-exceptions -flto"

build() { # compiler, output, flags...
    local compiler=$1 out=$2
    shift 2
    mkdir -p "$(dirname "$out")"
    "$compiler" $common "$@" "$src"/*.cpp "$src"/syzygy/tbprobe.cpp -o "$out"
    ls -l "$out"
}

if [ "$1" = host ]; then
    build g++ core/build/stockfish -DIS_64BIT -msse3 -mpopcnt -DUSE_POPCNT -lpthread
    exit
fi

out=${1:-app/src/main/jniLibs}
bin=$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
# 16 KB pages: some phones have them from Android 15 on.
phone="-static-libstdc++ -s -Wl,-z,max-page-size=16384 -Wl,--gc-sections -ffunction-sections ${LINK:--fPIE -pie}"
build "$bin/aarch64-linux-android26-clang++" "$out/arm64-v8a/libstockfish.so" $phone -DIS_64BIT -DUSE_POPCNT
build "$bin/armv7a-linux-androideabi26-clang++" "$out/armeabi-v7a/libstockfish.so" $phone -mthumb
build "$bin/x86_64-linux-android26-clang++" "$out/x86_64/libstockfish.so" $phone -DIS_64BIT -msse3 -mpopcnt -DUSE_POPCNT

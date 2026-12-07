#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 || -z "$1" ]]; then
    printf 'Usage: %s <jniLibs output directory>\n' "$0" >&2
    exit 2
fi

repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
crate="$repo_root/native/lesson-ocr"
ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
case "$(uname -s)" in
    Linux) host_tag=linux-x86_64 ;;
    Darwin) host_tag=darwin-x86_64 ;;
    *) printf 'Use the Android NDK on a Linux or macOS host.\n' >&2; exit 1 ;;
esac
if [[ -z "$ndk" || ! -x "$ndk/toolchains/llvm/prebuilt/$host_tag/bin/clang" ]]; then
    printf 'Set ANDROID_NDK_HOME to an installed Android NDK.\n' >&2
    exit 1
fi
if ! command -v cargo >/dev/null 2>&1; then
    printf 'Add Cargo and the Rust Android targets to PATH before building.\n' >&2
    exit 1
fi

clang="$ndk/toolchains/llvm/prebuilt/$host_tag/bin/clang"
cargo_target="${CARGO_TARGET_DIR:-$repo_root/build/lessonRustOcr/cargo-target}"
mkdir -p -- "$1" "$cargo_target"
output="$(cd -- "$1" && pwd)"
export CARGO_TARGET_DIR="$(cd -- "$cargo_target" && pwd)"
staging="$(mktemp -d "$output/.lesson-ocr.XXXXXXXX")"
trap 'rm -rf -- "$staging"' EXIT

build_abi() {
    local abi="$1" rust_target="$2" clang_target="$3"
    cargo build --manifest-path "$crate/Cargo.toml" --target "$rust_target" --release --locked --offline
    mkdir -p -- "$staging/$abi"
    "$clang" --target="$clang_target" -std=c11 -O2 -Wall -Wextra -Werror \
        -fvisibility=hidden -shared -fPIC -Wl,--exclude-libs,ALL -Wl,--no-undefined \
        -Wl,-soname,liblesson_ocr.so -Wl,-z,max-page-size=16384 \
        "$crate/jni.c" "$CARGO_TARGET_DIR/$rust_target/release/liblesson_ocr.a" \
        -o "$staging/$abi/liblesson_ocr.so"
}

build_abi armeabi-v7a armv7-linux-androideabi armv7a-linux-androideabi26
build_abi arm64-v8a aarch64-linux-android aarch64-linux-android26
build_abi x86 i686-linux-android i686-linux-android26
build_abi x86_64 x86_64-linux-android x86_64-linux-android26

for abi in armeabi-v7a arm64-v8a x86 x86_64; do
    mkdir -p -- "$output/$abi"
    mv -f -- "$staging/$abi/liblesson_ocr.so" "$output/$abi/liblesson_ocr.so"
done

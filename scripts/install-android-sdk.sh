#!/usr/bin/env bash
set -euo pipefail

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk_root" ]]; then
    printf 'Set ANDROID_HOME to the runner Android SDK.\n' >&2
    exit 1
fi

packages=()
if [[ ! -f "$sdk_root/platforms/android-36/android.jar" ]]; then
    packages+=("platforms;android-36")
fi
if [[ ! -x "$sdk_root/build-tools/35.0.0/aapt2" ]]; then
    packages+=("build-tools;35.0.0")
fi
if [[ "${1:-}" == "--with-ndk" && ! -f "$sdk_root/ndk/27.3.13750724/source.properties" ]]; then
    packages+=("ndk;27.3.13750724")
fi
if [[ ${#packages[@]} -eq 0 ]]; then
    printf 'The requested Android SDK packages are already installed.\n'
    exit 0
fi

sdk_manager="$sdk_root/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$sdk_manager" ]]; then
    sdk_manager="$(find "$sdk_root/cmdline-tools" -path '*/bin/sdkmanager' -type f | sort -V | tail -n 1)"
fi
if [[ ! -x "$sdk_manager" ]]; then
    printf 'Android Command-line Tools were not found under %s.\n' "$sdk_root" >&2
    exit 1
fi

JAVA_HOME="${JAVA_HOME_21_X64:-${JAVA_HOME:-}}" "$sdk_manager" --sdk_root="$sdk_root" \
    "${packages[@]}"

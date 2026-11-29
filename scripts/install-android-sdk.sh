#!/usr/bin/env bash
set -euo pipefail

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk_root" ]]; then
    printf 'Set ANDROID_HOME to the runner Android SDK.\n' >&2
    exit 1
fi

if [[ -f "$sdk_root/platforms/android-36/android.jar" && -x "$sdk_root/build-tools/35.0.0/aapt2" ]]; then
    printf 'Android platform 36 and build-tools 35.0.0 are already installed.\n'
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
    "platforms;android-36" "build-tools;35.0.0"

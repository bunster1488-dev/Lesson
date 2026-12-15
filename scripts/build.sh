#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
mode="${1:-debug}"
case "$mode" in debug|release|verify) ;; *) printf 'Usage: %s [debug|release|verify]\n' "$0" >&2; exit 2 ;; esac
java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}java"
if ! command -v "$java_bin" >/dev/null 2>&1; then
    printf 'JDK 17 is required. Set JAVA_HOME to its installation directory.\n' >&2
    exit 1
fi
java_level="$("$java_bin" -XshowSettings:properties -version 2>&1 | awk '/java.specification.version =/{print $3}')"
if [[ "$java_level" != 17 ]]; then
    printf 'Use JDK 17 for the pinned Android toolchain (found %s).\n' "$java_level" >&2
    exit 1
fi
if [[ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" && ! -f local.properties ]]; then
    printf 'Set ANDROID_HOME (SDK platform 36 and build-tools 35.0.0) or create untracked local.properties.\n' >&2
    exit 1
fi
# Fail before launching Gradle if its checked-in bootstrap has been replaced.
printf '%s  %s\n' '2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046' 'gradle/wrapper/gradle-wrapper.jar' | sha256sum --check --status
variant=debug
case "$mode" in
    debug)
        if [[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]]; then
            ./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug
            # Package all APKs in a fresh Gradle JVM and serialize ABI split workers.
            ./gradlew --no-daemon --max-workers=1 --stacktrace :app:assembleDebug
        else
            ./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
        fi
        ;;
    verify) ./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease ;;
    release)
        variant=release
        # Separate invocation guarantees this completes before release task execution.
        ./gradlew --no-daemon :app:verifyReleaseSigning
        ./gradlew --no-daemon -PlessonRustOcr=true :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
        ;;
esac
mkdir -p artifacts
{
    printf 'Lesson build report\nUTC: '
    date -u '+%Y-%m-%dT%H:%M:%SZ'
    printf 'Mode: %s\nJava specification: %s\nGit revision: ' "$mode" "$java_level"
    git rev-parse --verify HEAD 2>/dev/null || printf 'uncommitted\n'
    printf '\nWorking tree:\n'
    git status --short 2>/dev/null || true
    printf '\nAPK SHA-256 (%s):\n' "$variant"
    find "app/build/outputs/apk/$variant" -type f -name '*.apk' -print0 | sort -z | xargs -0 -r sha256sum
    if [[ "$mode" == verify ]]; then
        printf '\nRelease verification artifacts (unsigned unless an owner key is configured):\n'
        find app/build/outputs/apk/release -type f -name '*.apk' -print0 | sort -z | xargs -0 -r sha256sum
    fi
    printf '\nUnit test XML: app/build/test-results/\nLint reports: app/build/reports/\n'
    printf 'Build completion does not establish feature completeness, device performance or model inference quality.\n'
} > artifacts/build-report.txt
cat artifacts/build-report.txt

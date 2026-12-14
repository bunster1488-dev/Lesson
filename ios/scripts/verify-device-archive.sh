#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."

if [[ "$(uname -s)" != Darwin ]]; then
    echo "Device archive verification requires macOS, Xcode 26 and the iOS SDK." >&2
    exit 1
fi
for tool in git xcodegen xcodebuild xcrun python3; do
    command -v "$tool" >/dev/null || { echo "Missing required command: $tool" >&2; exit 1; }
done

mkdir -p DerivedData
out="$(mktemp -d "$PWD/DerivedData/DevicePreflight.XXXXXX")"
echo "Device verification output: $out"
git rev-parse HEAD > "$out/commit.txt"
xcodebuild -version | tee "$out/xcode-version.txt"
if ! grep -Eq '^Xcode 26([. ]|$)' "$out/xcode-version.txt"; then
    echo "Select Xcode 26 before creating the device archive." >&2
    exit 1
fi
xcodegen generate --spec project.yml 2>&1 | tee "$out/xcodegen.log"
xcodebuild -project Lesson.xcodeproj -scheme Lesson -configuration Release \
    -destination 'generic/platform=iOS' -derivedDataPath DerivedData/DeviceBuild \
    -archivePath "$out/Lesson.xcarchive" -resultBundlePath "$out/Archive.xcresult" \
    CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO archive 2>&1 | tee "$out/xcodebuild.log"

python3 - "$out/Lesson.xcarchive" <<'VERIFY' | tee "$out/device-verification.txt"
import pathlib
import plistlib
import re
import subprocess
import sys

archive = pathlib.Path(sys.argv[1])
app = archive / "Products/Applications/Lesson.app"
extension = app / "PlugIns/LessonLiveWidget.appex"
for bundle, expected_id in ((app, "app.lesson.ios"), (extension, "app.lesson.ios.live")):
    with (bundle / "Info.plist").open("rb") as record:
        info = plistlib.load(record)
    if info.get("CFBundleIdentifier") != expected_id or info.get("CFBundleSupportedPlatforms") != ["iPhoneOS"]:
        raise SystemExit(f"{bundle.name}: unexpected identifier or platform")
    binary = bundle / info["CFBundleExecutable"]
    architecture = subprocess.check_output(["xcrun", "lipo", "-archs", str(binary)], text=True).split()
    if "arm64" not in architecture:
        raise SystemExit(f"{bundle.name}: missing arm64 architecture")
    build = subprocess.check_output(["xcrun", "vtool", "-arch", "arm64", "-show-build", str(binary)], text=True)
    if not re.search(r"^\s*platform\s+IOS\s*$", build, re.MULTILINE):
        raise SystemExit(f"{bundle.name}: arm64 slice is not built for iOS devices")
    if not re.search(r"^\s*minos\s+17(?:\.0)*\s*$", build, re.MULTILINE):
        raise SystemExit(f"{bundle.name}: the arm64 deployment target is not iOS 17.0")
    print(f"{bundle.name}: {expected_id}, iPhoneOS, arm64, minimum iOS 17.0")
print("Unsigned preflight only: these products cannot be installed or distributed.")
VERIFY

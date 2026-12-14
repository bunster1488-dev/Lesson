#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."

family="${1:-iPhone}"
case "$family" in
    iPhone|iPad) ;;
    *) echo "Usage: $0 [iPhone|iPad]" >&2; exit 2 ;;
esac
if [[ "$(uname -s)" != Darwin ]]; then
    echo "Simulator verification requires macOS with Xcode 26 and an iOS Simulator runtime." >&2
    exit 1
fi
for tool in swift xcodegen xcodebuild xcrun python3; do
    command -v "$tool" >/dev/null || { echo "Missing required command: $tool" >&2; exit 1; }
done

mkdir -p DerivedData
result_dir="$(mktemp -d "DerivedData/Verification.${family}.XXXXXX")"
echo "Verification output: $result_dir"
xcodebuild -version | tee "$result_dir/xcode-version.txt"
if ! grep -Eq '^Xcode 26([. ]|$)' "$result_dir/xcode-version.txt"; then
    echo "Select Xcode 26 before running simulator verification." >&2
    exit 1
fi
swift test 2>&1 | tee "$result_dir/swift-test.log"
xcodegen generate --spec project.yml 2>&1 | tee "$result_dir/xcodegen.log"
xcrun simctl list devices available --json > "$result_dir/devices.json"
device="$(python3 - "$family" "$result_dir/devices.json" <<'SELECT'
import json
import sys

family, path = sys.argv[1:]
with open(path, encoding="utf-8") as listing:
    devices = json.load(listing)["devices"]

def version(item):
    return tuple(int(part) for part in item.rsplit(".iOS-", 1)[1].split("-"))

for runtime in sorted((key for key in devices if ".iOS-" in key), key=version, reverse=True):
    matches = [entry for entry in devices[runtime]
               if entry.get("isAvailable") and entry["name"].startswith(family)]
    if matches:
        print(matches[0]["udid"])
        break
else:
    sys.exit(f"No available {family} simulator on this runner")
SELECT
)"
xcodebuild -project Lesson.xcodeproj -scheme Lesson -derivedDataPath DerivedData \
    -resultBundlePath "$result_dir/Lesson.xcresult" \
    -destination "platform=iOS Simulator,id=$device" -parallel-testing-enabled NO \
    CODE_SIGNING_ALLOWED=NO test 2>&1 | tee "$result_dir/xcodebuild.log"

extension=DerivedData/Build/Products/Debug-iphonesimulator/Lesson.app/PlugIns/LessonLiveWidget.appex
test -f "$extension/Info.plist" || { echo "Lesson Live extension was not embedded" >&2; exit 1; }

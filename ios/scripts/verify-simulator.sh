#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."

swift test
xcodegen generate --spec project.yml
device="$(xcrun simctl list devices available --json | python3 -c '
import json, sys
devices = json.load(sys.stdin)["devices"]
for runtime, entries in sorted(devices.items(), reverse=True):
    if ".iOS-" not in runtime:
        continue
    ios = [entry for entry in entries if entry.get("isAvailable") and entry["name"].startswith("iPhone")]
    if ios:
        print(ios[0]["udid"])
        break
else:
    sys.exit("No available iPhone simulator on this runner")
')"
mkdir -p DerivedData
result_dir="$(mktemp -d DerivedData/Verification.XXXXXX)"
xcodebuild -project Lesson.xcodeproj -scheme Lesson -derivedDataPath DerivedData \
    -resultBundlePath "$result_dir"/Lesson.xcresult \
    -destination "platform=iOS Simulator,id=$device" -parallel-testing-enabled NO \
    CODE_SIGNING_ALLOWED=NO test

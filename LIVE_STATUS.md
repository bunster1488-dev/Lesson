# LIVE STATUS · 30.11.2026 · Europe/Chisinau

- Android 8.8 prerelease is live: https://github.com/bunster1488-dev/Lesson/releases/tag/v8.8 (arm64 + x86_64 debug APK, API 36 verified).
- Began Lesson Wear in `wear/lesson-band9pro`: Xiaomi Vela JS, compact AMOLED clock/schedule screen, cached schedule, versioned watch interconnect receiver.
- Vela `aiot-toolkit 2.0.5` build succeeded; debug RPK archive passed integrity check. Two schedule unit tests pass. Physical Band 9 Pro and Vela emulator were not available.
- Wear boundaries: Android sender/companion is not implemented; Xiaomi requires matching app identity/signature for interconnect. Official API matrix says network requests are unsupported on Band 9/9 Pro.
- Current build artifact: `wear/lesson-band9pro/dist/app.lesson.debug.0.1.0.rpk`; debug signature, not for stable distribution. No RPK release published.
- Next: continue Wear sync protocol/Android bridge and target-device integration; then improve diary OCR with a free vision API through Android, compare with current OCR on the same samples, and account for privacy/age constraints.
- Disk after toolkit install/build: about 2.7 GB free (97% used); clean ignored Node modules after finishing this block.

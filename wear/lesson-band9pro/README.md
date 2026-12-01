# Lesson Wear · Xiaomi Smart Band 9 Pro

Compact Vela quick app for the CN Smart Band 9 Pro. The phone sends a dated timetable through Xiaomi interconnect; the band keeps the latest schedule locally and shows current/next lesson, break time, and a second-accurate countdown while offline.

## Build and checks

```sh
npm ci
npm test
npm run build
```

The build creates a development `.rpk` under `dist/`. A successful build verifies packaging and JavaScript compilation, not installation or runtime on a physical band.

## Pairing and sync

1. In Notify for Xiaomi, open **Device → Third party app** and install the RPK.
2. Keep Notify connected to the band and open Lesson on the phone. On the first paired run, allow the device communication prompt; if needed, use **Settings → Lesson on your watch → Sync watch through Notify for Xiaomi** to retry.
3. After the first schedule arrives, the watch keeps its dated timetable and phone-time offset locally. It continues the clock/countdown and uses that saved schedule when the phone link is unavailable; reconnecting Lesson refreshes it.

Android and RPK package identities/signatures must match for interconnect. This preview RPK is signed with the same local Android debug key as its APK. No physical band was available here, so end-to-end pairing remains unverified. This debug signing key is local to the build machine; don't use the RPK with APKs built under another signing key.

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

1. Install the Vela package on a compatible CN-firmware Band 9 Pro using Xiaomi's supported tooling.
2. Pair the band in Mi Fitness and allow device communication when prompted.
3. In Lesson, open **Settings → Lesson on your watch → Connect and sync Xiaomi watch**.
4. Later timetable edits sync automatically after the first successful link; the watch retains its last schedule offline.

Android and RPK package identities/signatures must be compatible for interconnect. The checked-in RPK is signed with the toolkit development certificate, and no physical band was available here, so end-to-end pairing remains unverified. Do not treat this preview as a production-signed watch app.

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

1. In Notify for Xiaomi, keep the band connected, then open **Device → Third party app** and install the matching Lesson RPK.
2. Open Lesson on the band and tap **Check connection**. The band runs Vela interconnect diagnostics and shows whether the phone app is missing, timing out, or reachable.
3. Open Lesson on the phone and band, and accept the one-time phone permission prompt. Lesson now retries automatically when opened/resumed and after timetable changes; Settings sync is an optional manual retry.
4. The band can also run **Check connection**/**Sync now**. The clock renders each pair of digits in fixed-width cells, so seconds never resize or wrap the row; it uses a request/response time estimate and refreshes at second boundaries. The last dated timetable and phone-time offset are cached for offline use.

For Smart Band 9 Pro, do not let Mi Fitness and Notify connect to the band at the same time. Notify lists Mi Fitness as requiring uninstall for this model; its help page says the official app can reclaim the exclusive Bluetooth connection in the background. Keep Notify as the connected companion while using Lesson.

Android and RPK package identities/signatures must match for interconnect. This preview RPK is signed with the same local Android debug key as its APK. No physical band was available here, so end-to-end pairing remains unverified. This debug signing key is local to the build machine; don't use the RPK with APKs built under another signing key.

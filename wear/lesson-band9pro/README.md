# Lesson Wear · Xiaomi Smart Band 9 Pro

Initial Xiaomi Vela JS/RPK project for the CN Smart Band 9 Pro target. The build currently provides a compact AMOLED clock/schedule screen, local schedule persistence, a versioned schedule request/snapshot channel, and a tested schedule-state calculator.

## Build and check

Requires Node.js 18+.

```sh
npm ci
npm test
npm run build
```

The AIoT-toolkit build writes a debug `.rpk` under `dist/`. A successful archive build does **not** confirm installation or runtime compatibility on the target band.

## Current boundary

- Android `app.lesson` companion sender and paired signing certificate are not integrated. Xiaomi's interconnect documentation requires matching package identity and matching signatures between the Android app and RPK.
- Xiaomi's official API matrix marks `system.request` unsupported on Xiaomi Band 9/9 Pro. Network API use is therefore not a viable sync fallback on this target.
- The local build uses the toolkit's development certificate. Do not publish it as a production package.
- No physical band or Vela emulator was available in this session; installation, CN firmware behavior, and screen rendering remain unverified.

See [Wear feasibility and protocol notes](../../docs/Wear/README.md).

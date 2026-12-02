# Lesson Wear · Xiaomi Smart Band 9 Pro

Offline timetable-only Vela app for the CN Smart Band 9 Pro. It shows the built-in five-day, 35-lesson timetable and lets you switch weekdays on the band.

This build has no phone companion integration: no interconnect API, Bluetooth messaging, phone schedule import, watch storage access, or phone-sync controls. The timetable is bundled in the RPK and works without a phone.

## Install and build

Remove the previous Lesson RPK from the band, then install the `Lesson-Wear-0.3.0-offline.rpk` artifact from the 0.3.0 release.

To build locally:

```sh
npm ci
npm test
npm run build
```

The build creates a development `.rpk` under `dist/`. Build and unit-test success do not substitute for launching it on the target physical band. The 0.3.0 CN firmware startup still requires owner verification.

## Timetable

The bundled timetable is in `src/common/schedule.js`; update that file to change lesson names or times. Phone synchronization is intentionally disabled in this version.

# Lesson Wear · Xiaomi Smart Band 9 Pro

Offline Vela app for the CN Smart Band 9 Pro. The home screen shows the local time, current lesson or break, countdown, progress, next lesson, and the number of lessons left today. Open the timetable to browse all 35 lessons across five weekdays.

This build has no phone companion integration: no interconnect API, Bluetooth messaging, phone schedule import, watch storage access, or phone-sync controls. The timetable is bundled in the RPK and works without a phone.

Tap **Цвет** to cycle through six saved accent colors. Short vibration reminders run while Vela executes Lesson. Turning off the display does not explicitly stop the reminder loop, but the firmware can suspend the app and miss a reminder.

## Install and build

Remove the previous Lesson RPK from the band, then install the `Lesson-Wear-0.3.2-offline.rpk` artifact from the 0.3.2 release.

To build locally:

```sh
npm ci
npm test
npm run build
```

The build creates a development `.rpk` under `dist/`. Build and unit-test success do not substitute for launching it on the target physical band. The 0.3.2 CN firmware startup still requires owner verification.

## Timetable

The bundled timetable is in `src/common/schedule.js`; update that file to change lesson names or times. Phone synchronization is intentionally disabled in this version.

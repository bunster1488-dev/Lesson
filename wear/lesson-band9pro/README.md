# Lesson Wear · Xiaomi Smart Band 9 Pro

Compact Vela quick app for the CN Smart Band 9 Pro. The phone sends a dated timetable through Xiaomi interconnect; the band keeps the latest schedule locally and shows current/next lesson, break time, and a second-accurate countdown while offline.

Open **Расписание** on the band to browse the seven lessons for any weekday. This view uses the 35-lesson timetable shipped with the app and works on first launch without a phone. The main clock uses the synced daily schedule when available and the built-in week otherwise.

In 0.2.9, the watch opens offline and initializes Xiaomi interconnect when you tap **Проверить связь**. If you are updating from 0.2.8 after a reboot, remove the older package before sideloading the new one.

## Редактор на браслете

Откройте «Расписание» и выберите день. Нажмите существующий урок или «+ Урок». Стрелки выбирают предмет из встроенного списка, кнопки «−» и «+» меняют начало и конец, кнопка «Шаг» переключает 1 и 5 минут. Lesson проверяет порядок времени и пересечения, а удаление требует подтверждения. Изменённые дни сохраняются офлайн и имеют приоритет на браслете при отсчёте. В Android они автоматически не отправляются.

## Build and checks

```sh
npm ci
npm test
npm run build
```

The build creates a development `.rpk` under `dist/`. A successful build verifies packaging and JavaScript compilation, not installation or runtime on a physical band.

## Pairing and sync

1. Install the matching Lesson RPK with a Vela-capable app manager. Keep only one companion app connected to the band; for the user's setup, that is Mi Fitness.
2. Open Lesson on the band and tap **Check connection**. The band reports whether the XMS channel responds or times out.
3. Open Lesson on the phone, approve its interconnect permission if shown, then use **Settings → Sync watch**. Lesson retries after app resume and timetable changes once an XMS node is available.
4. The band can also run **Check connection**/**Sync now**. Its clock refreshes each second and the last dated timetable is cached for offline use.

### Important: Mi Fitness pairing is not enough by itself

The Android app uses Xiaomi's XMS `system.interconnect` channel. Xiaomi's [Vela interconnect guide](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html) requires matching companion/RPK package and signing identity; its [troubleshooting guide](https://iot.mi.com/vela/quickapp/en/guide/other/faq.html) routes third-party Vela connectivity through Xiaomi's business-group onboarding. Therefore Mi Fitness can show the band as connected while Lesson still has no XMS node. The phone now reports this separately instead of saying only “can't connect.” Official access requires Xiaomi authorization. On a rooted phone, [MiWearBridge](https://github.com/batareya16/MiWearBridge) is an unofficial LSPosed workaround that hooks Mi Fitness; it is external, optional, and not bundled in Lesson.

Android and RPK package identities/signatures must match for interconnect. The development RPK must be installed alongside the APK built with the same local debug key. No physical band was available here, so end-to-end pairing remains unverified.

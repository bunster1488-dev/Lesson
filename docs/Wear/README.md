# Lesson Wear · Xiaomi Smart Band 9 Pro

Target: Xiaomi Smart Band 9 Pro Vela Quick App, 336 × 480 display, `designWidth: 168`.

## Current implementation

- The RPK shows a wall clock with second ticks, an active/upcoming lesson or break countdown, and progress.
- The Android companion sends a dated 14-day schedule through Xiaomi's XMS SDK (`xms-wearable-lib_1.4_release.aar`). The phone-side peer is Mi Fitness / Xiaomi Wear (`com.xiaomi.wearable` or `com.mi.health`); Notify can sideload an RPK but is not the XMS sync host.
- Schedule, timezone and phone clock offset are saved in Vela storage. After first sync the watch keeps using its local copy when the phone is offline; on-screen retries request the latest schedule when the link returns.
- RPK and Android debug APK are signed with the same local Android debug key for this preview. Signing files are intentionally excluded from Git. Other APK signing identities require rebuilding the RPK with their matching key.

## Install and link

Pair Band 9 Pro in **Mi Fitness**, keep it connected there, install the Lesson RPK on the band with a compatible sideload method, then open Lesson on both devices and approve the XMS/interconnect permission. Retry from **Settings → Lesson on your watch**. Installing an RPK through Notify does not make Notify the data transport. The Android APK and RPK must use the same package and signing key.

## Interconnect research

- The linked BandBBS gallery post provides compiled APK/RPK attachments, not a public source repository. An open-source analog is [mi-band9-gaodenav](https://github.com/1roundtrip/mi-band9-gaodenav): its Android app uses the same XMS AAR and sends JSON over XMS to a Vela app's `@system.interconnect` listener.
- Xiaomi's [Vela interconnect guide](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html) specifies the `system.interconnect` channel and requires the Android and Quick App package names and signatures to match.
- The earlier device check had Notify connected but Mi Fitness absent; therefore XMS returning zero phone-side nodes is consistent with the wrong host being active. [MiWearBridge](https://github.com/batareya16/MiWearBridge) documents a separate unofficial LSPosed workaround for Mi Fitness app-bond/online-status failures; it hooks Mi Fitness and is not part of Lesson's normal transport.

## Physical-device check · 2026-12-01

- Redmi Note 10 Pro on Project Infinity X / Android 17 (API 37), Notify for Xiaomi 24.1.0, and Band 9 Pro (model 7015, firmware 3.1.190).
- The earlier check found Notify connected and `Lesson` (`app.lesson`) listed among its Third-party Apps, but Mi Fitness was not installed. This confirms RPK sideloading only; it does not establish the XMS phone link.
- Lesson 8.32 reported no connected XMS node under that setup. The next meaningful check is through Mi Fitness; no phone or watch screen was accessed during the current source review.
- RPK 0.2.4 did not resolve the infinite “Проверяю связь…” state: the page's `onHide()` lifecycle canceled its local timeout when the system interconnect UI took focus. RPK 0.2.5 keeps the timeout alive across hide/show and persists its deadline so the error state is restored if the page is recreated. This build is prepared for owner-side installation; no further phone/screen inspection was performed.
- The first phone-initiated sync in Lesson 8.34 now follows the working XMS order: check permission, launch `/pages/index`, await listener registration, then send the dated schedule. Background timetable sync does not relaunch the watch app.

See [Xiaomi's interconnect guide](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html), the [open-source navigation example](https://github.com/1roundtrip/mi-band9-gaodenav), and [MiWearBridge's notes on XMS app-bond limitations](https://github.com/batareya16/MiWearBridge).

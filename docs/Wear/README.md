# Lesson Wear · Xiaomi Smart Band 9 Pro

Target: Xiaomi Smart Band 9 Pro Vela Quick App, 336 × 480 display, `designWidth: 168`.

## Current implementation

- The RPK shows a wall clock with second ticks, an active/upcoming lesson or break countdown, and progress.
- The Android companion sends a dated 14-day schedule using Notify's `xms-wearable-lib_1.4_release.aar`. The app declares Android package visibility queries for Notify's companion service.
- Schedule, timezone and phone clock offset are saved in Vela storage. After first sync the watch keeps using its local copy when the phone is offline; on-screen retries request the latest schedule when the link returns.
- RPK and Android debug APK are signed with the same local Android debug key for this preview. Signing files are intentionally excluded from Git. Other APK signing identities require rebuilding the RPK with their matching key.

## Install and link

In Notify for Xiaomi, use **Device → Third party app** to install the RPK. Open Lesson on Android and allow the one-time device communication prompt. If sync needs retrying, use **Settings → Lesson on your watch → Sync watch through Notify for Xiaomi**. Pairing the band in Notify alone does not create an authenticated Lesson app channel; Notify's custom AAR, package visibility, matching RPK/APK signatures and permission are all required.

## Acceptance still needed

No physical Band 9 Pro is attached to this development environment. Reinstall the RPK and APK from the same preview release, then verify first sync, clock ticks through sleep/wake, active class/break countdown, and offline schedule persistence on the target band. See [Xiaomi's interconnect guide](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html), [Xiaomi's interconnect FAQ](https://iot.mi.com/vela/quickapp/en/guide/other/faq.html), and [Notify's developer instructions](https://www.mibandnotify.com/xiaomi-mi-band/notify-xms-app-instructions.php).

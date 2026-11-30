# Lesson Wear: current implementation boundary

Target: Xiaomi Smart Band 9 Pro CN, 336 × 480 physical display, Vela JS Quick App. Current prototype uses AIoT-toolkit 2.0.5 and `designWidth: 168`.

## Implemented

- Vela project and valid debug RPK build.
- AMOLED clock/date view with empty, active-lesson, next-lesson, progress, and cached schedule states.
- Schedule v1 packet: `lesson.schedule.request` and `lesson.schedule.snapshot`; incoming rows are validated and stored with `system.storage`.
- Pure schedule logic covered by Node tests.

## Integration blockers

1. Android sender is not implemented. It must export the Android timetable and receive/satisfy the v1 watch request.
2. Xiaomi's interconnect guide requires the Vela package identity and signing certificate to match the companion Android app. The Android project currently has `applicationId = app.lesson`; its distribution signing key is not available in this project session. The prototype currently uses the AIoT development key and cannot establish authenticated production interconnect.
3. Xiaomi's official API support table says `system.request` is unsupported on Band 9/9 Pro. Do not build cloud/API recognition or network timetable sync on the watch. Use Android as the network gateway if interconnect works on the user's CN firmware.
4. The official RPK sideload procedure is described in [Xiaomi Vela FAQ](https://iot.mi.com/vela/quickapp/en/guide/other/faq.html), but custom install and runtime on the exact target firmware still require the user's physical band.

## Next work

1. Integrate an Android `WearTransport` sender only after Android's RPK signing identity is established; add request/response, schema versioning, timeout, ACK/retry and offline cache tests.
2. Install debug RPK on the actual CN band; verify Cyrillic, dimensions, wake/sleep, reconnect and persisted schedule.
3. Add the schedule list, break states, and quick navigation after the baseline rendering is accepted.
4. After the wearable path is complete, revisit diary OCR. The current OCR results are too weak; evaluate a free vision API through Android (not the band), with privacy/age eligibility and a local fallback, then compare against the existing local models on the same diary samples.

## Primary references

- [Xiaomi Vela toolkit CLI](https://iot.mi.com/vela/quickapp/en/tools/toolkit/start.html)
- [Xiaomi Vela manifest](https://iot.mi.com/vela/quickapp/en/guide/framework/manifest.html)
- [Xiaomi Vela device interconnect](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html)
- [Xiaomi Vela request support matrix](https://iot.mi.com/vela/quickapp/en/features/network/request.html)

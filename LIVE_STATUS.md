# LIVE STATUS · 30.11.2026 · Europe/Chisinau

- Lesson 8.10 background-update block built; arm64 installed and launched on Android 16/API 36. SHA-256 arm64 `586aa951f9ca885d27dc0cf229483f9c7b69ced25b2923a77a4d5f24bcfccc6d`, x86_64 `6ac76077d9bfbce9fb3e0682f5c30fa4087f795ff8ba686a37aa77fa010ed49f`.
- Background Live Update schedules one alarm for the next lesson start/end; the system chronometer counts between boundaries. No always-running service or background polling is used.
- Exact alarms are optional special access on Android 12+; without it, the battery-friendly inexact alarm may be deferred by Android. Notification permission and OEM background policies also apply.
- Verification passed: timetable-boundary JVM test and 3 API 36 instrumented tests (button absent before gesture, triple swipe on wide screen, Live Update countdown/privacy).
- Control quick-access button was removed from the active lesson view; “Сейчас контрольная” remains on the screen reached after the three downward swipes.
- APK 8.9 is published at https://github.com/bunster1488-dev/Lesson/releases/tag/v8.9; 8.10 is built locally and awaits the next release upload.
- Next requested blocks: one-off shortened days/weeks and substitutions, richer LessCards, tactile outlined/dragged buttons and flat grey dock, adaptive system colors, reorderable Home widgets, free/custom AI-provider options. Wear hardware acceptance remains open.

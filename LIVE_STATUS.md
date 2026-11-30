# LIVE STATUS · 30.11.2026 · Europe/Chisinau

- APK 8.11 with background Live Updates, any-area triple swipe and temporary shortened schedules published: https://github.com/bunster1488-dev/Lesson/releases/tag/v8.11.
- Lesson 8.11 adds temporary 1/7/14-day shortened schedules. Room 7→8 migration and install/launch on API 36 succeeded; duration and break settings affect Today, Planner, widget, Live Update and quiet mode, and are included in backups.
- The exam quick-access button is absent on the active-lesson screen. Three swipes from different screen areas reveal it; pointer capture uses the initial event pass so child controls cannot consume the gesture.
- Verification passed: timetable/override/backup JVM tests and targeted API 36 tests for arbitrary swipe start points, 14-day settings and background Live Update. Latest debug arm64/x86_64 build succeeded.
- Background updates use one alarm for the next boundary, not a persistent service. Precise delivery needs optional Android Alarms & reminders access; otherwise the battery-saving inexact alarm may be delayed. Notifications and OEM policies also apply.
- Next: manual/photo/AI timetable substitutions, reorderable Home widgets, richer LessCards, tactile outlined/dragged controls and flat grey dock, adaptive system colors, and safe free/custom AI-provider integration.
- A provider key embedded in a client APK is extractable; no no-sign-up unlimited free model endpoint is suitable to hard-code. Custom provider credentials should be user supplied and stored securely; provider limits and terms need validation.

# LIVE STATUS · 30.11.2026 · Europe/Chisinau

- APK 8.8 preview built and launched on Android 16/API 36; arm64 SHA `de1e8949…d99cdf0`, x86_64 SHA `e3a80c49…900eeb7e`.
- Active lesson is a black full-screen view without app navigation: current subject, lesson number, seconds countdown, progress, next subject, break interval, remaining lesson count; entrance animation included.
- API 36 ongoing Live Update shows current subject, countdown, next subject and break; the public lock-screen version hides the subject. User notification permission prompt appeared on first launch; system Live Updates permission is linked from Settings.
- Typography globally uses local Unbounded for headings and Google Sans Flex for remaining roles; weight/width/optical axes adapt to role and timer scales by available width/font scale.
- Verification: 5 targeted API 36 UI tests passed (three swipe cases, minimal screen, Live Update notification). JVM unit tests passed. OCR inference/Room tests passed earlier on API 36; full suite not rerun.
- APK files: `outputs/Lesson-8.8-live-update-typography-arm64-debug.apk` and `outputs/Lesson-8.8-live-update-typography-x86_64-debug.apk`; debug previews, not production-signed releases. Live Updates promotion may require user/OEM settings.
- Release status: local commit `f19f70e` is saved; GitHub push/release is blocked because `gh` and an authenticated Git credential are unavailable in this environment. The shared PAT was not reused.
- Next: check notifications/lock-screen on a physical phone, then continue independent Android backlog and start Lesson Wear. Root `/` has 3.6 GB free (95% used); avoid unnecessary duplicate APKs.

# LIVE STATUS · 29.11.2026 · Europe/Chisinau

- Android 16/API 36: lesson-library/search, subject-scoped local RAG path, active lesson clock and visible study entry remain in APK; exam tasks persist in Room v6; AI study session state persists in Room v7.
- APK 8.5 preview: `outputs/Lesson-8.5-exam-reminders-debug.apk`; due-date-aware preparation and weekly exam reminder included; debug-signed, not a production release; SHA `2ee53b13…0506a8a6`.
- Verification: Room database close/reopen/resume test passed; compact and wide three-swipe UI tests passed on Android 16; 68 unit tests passed (0 failures); Room and compact/wide gesture UI tests passed; exam-preparation eligibility/callback UI test passed; exam reminder Room boundary test passed; APK 8.5 build succeeded. Earlier 9-case class run had 8 pass/1 viewport test failure; targeted rerun passed after fix.
- Matrix updated: `FEATURE_MATRIX.md`; remaining technical queue: `NEEDS_STRONG_MODEL.md`.
- Next: finish OCR diary scanning and textbook/RAG integration, then diary OCR, compatible AI provider, full exam practice plan, FSRS, schedule templates, settings and Wear. Gemini is currently excluded by its age/use terms and free-tier prompt handling.
- Quick access is a visible navigation flow; returning from background lands on the normal Lesson home and retains session for explicit continuation.
- Remaining estimates: diary OCR 12–24 h; AI model verification/exam reminders and practice plan 8–16 h; provider evaluation/integration 6–12 h; schedule templates and configurable Home 8–16 h; FSRS 6–10 h; design/audit 8–16 h; Wear 24–50 h. Full Android core: ~55–100 h; Wear extra 24–50 h.
- Device: API 36 emulator, no physical phone attached. Wide-screen test ran at 380×820 dp; compact at 320×740 dp. Disk: check `df -h / /mnt/data` before next full build.

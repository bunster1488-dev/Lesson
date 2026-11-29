# LIVE STATUS · 29.11.2026 · Europe/Chisinau

- Android 16/API 36: lesson-library/search, subject-scoped local RAG path, active lesson clock and visible study entry remain in APK; new exam task type and 3 importance levels persist in Room v6.
- APK 8.2 preview: `outputs/Lesson-8.2-exam-prep-debug.apk`; SHA `3ec9d65f…06117aa6`; debug-signed, not a production release.
- Verification: 64 JVM/Room tests and debug APK build passed; exam task editor→Room scenario passed on Android 16. Earlier 9-case class run had 8 pass/1 viewport test failure; targeted rerun passed after fix.
- Matrix updated: `FEATURE_MATRIX.md`; remaining technical queue: `NEEDS_STRONG_MODEL.md`.
- Next: transparent exam preparation session, OCR diary feasibility/implementation, textbook-to-real-model end-to-end test, and an AI provider whose terms support school-age users. Gemini is currently excluded by its age/use terms and free-tier prompt handling.
- Hidden triple-swipe access during an active test remains out of scope; transparent study entry is retained.
- Remaining estimates: diary OCR 12–24 h; AI session/exam prep 10–20 h; provider evaluation/integration 6–12 h; schedule templates and configurable Home 8–16 h; FSRS 6–10 h; design/audit 8–16 h; Wear 24–50 h. Full Android core: ~55–100 h; Wear extra 24–50 h.
- Device: API 36 emulator, no physical phone attached. Disk after build: check `df -h / /mnt/data` before next full build; `/` had ~5.9 GiB free during this run.

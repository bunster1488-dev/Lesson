# LIVE STATUS · Lesson · 1 Dec 2026

- Local Candidate 8.25 (versionCode 26): saved AI provider now restores its endpoint/model while keeping the secret hidden; success is explicit, and provider fields stay editable during local model transfers. LessCards uses FSRS-6 with published defaults and 90% desired retention; Room v11 stores stability, difficulty, last-review day and lapse count. Backup v8 round-trips FSRS fields and old backups remain supported.
- Verification: 95/95 JVM tests pass; debug APKs and Android-test APK compile. Added a regression assertion that saved public provider details contain no key. Added a v10→11 migration test, but no emulator/device is attached to run it.
- Local APKs: `outputs/Lesson-8.25-arm64-debug.apk` SHA-256 `94dabcb14bf6a859ab37a709cc6a8b72f1736019e7c90b7efd49e86eee6f2cdf`; `outputs/Lesson-8.25-x86_64-debug.apk` SHA-256 `b3d97caad2f8e8da59d27ea0887309868389d1f16cb8cc95873d0df72943013a`. Not published while the broader requested app work and Android device acceptance remain open.

- Candidate 8.24 Preview, versionCode 25: debug APKs published at GitHub prerelease v8.24; code is committed through `cddc8dc`.
- Verification: 93/93 JVM tests; main and Android-test sources compile and APKs assemble. API 36 UI run lost its emulator after 40/50 tests; fresh device rerun remains.
- Implemented: sick-day pause/recovery, whole-screen triple swipe, animated lesson digits, visual widget editor, attachments in AI chat, and a launcher widget with live countdown.
- Android 16 Live Update fix: correct promotion-settings action, removed disqualifying colorization/static end-dot, second-accurate progress, and low-wakeup five-minute background progress updates; actual OS promotion still depends on Android settings/OEM.
- No emulator is attached now; physical Redmi/keyguard acceptance remains open. 3.8 GB disk space remains.
- GitHub v8.24 prerelease is confirmed with three uploaded assets: arm64 APK, x86_64 APK, and Wear RPK prototype. It is not a stable release.
- SHA-256 arm64: `584aad19fa24ac3c7a6043b75d3628d03c899405f38db5925bd81010e747d9ac`; x86_64: `4806a42143e2aafefc7b833999f73638212a330f1ef8cdf50f8c0a9298c9de20`.

## Rough remaining effort · Android only, excluding Wear

- OCR diary auto-entry, confidence handling and real-photo acceptance: 8–16 h.
- Textbook visual/RAG end-to-end with real providers and image answers: 8–16 h.
- Anonymous/free provider strategy, resilient fallback and user-provider flow: 10–18 h.
- Contextual exam/study session completion and notifications: 8–14 h.
- Flexible home layout/widgets and advanced settings/onboarding: 14–26 h.
- LessCards statistics, import/export polish and study UX: 6–12 h.
- Photomath-style formula OCR, symbolic steps and graphing: 30–60 h.
- Visual/accessibility pass, API 36/OEM device acceptance, regression and release: 16–28 h.
- Estimated remaining work to a complete Android release: **100–190 focused engineering hours**; the range includes uncertain OCR, math-engine and OEM work, but excludes Lesson Wear.

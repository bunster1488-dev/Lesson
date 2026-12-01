# LIVE STATUS · Lesson · 30 Nov 2026

- APK 8.19 built and installed on API 35; main activity launched without a fatal exception.
- Visual fix: Planner first-subject action no longer overflows at 130% system font; screenshot rechecked, font scale restored to 100%.
- Tests: `ProgressEmptyStateTest` 1/1 passed; debug and Android test APK assembly succeeded using JDK 17.
- Public GitHub release verified: [v8.19](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.19); the API reports both APK assets and exact SHA-256 matches.
- UI audit sampled: Today, Planner, Progress, menu, Settings, LessCards, AI, Calculator, Library, diary scan, substitutions, subject editor, widget editor. Remaining: populated grades/RAG/OCR results, API 36, Redmi/OEM, live AI inference, active-lesson screenshot. Planner, menu and Settings were sampled at 200% font scale; scrolling keeps actions and controls reachable. Active-lesson gesture is implemented across the full surface; the visible `Сейчас контрольная` action opens the contextual helper after the third swipe. Counter test 3/3; fresh instrumentation did not start on this AVD run.
- Typography and theme retained: Unbounded + Google Sans Flex, AMOLED black + charcoal, no liquid glass.
- APK SHA-256: arm64 `ddbd50359c9bf1bb4fc5cf91f6829a8651f459c7be1a42ab95b8a6688cbe9c93`; x86_64 `0d8a199a34ddbb27a146bf25c54949615e5119df662d26b02e9d56c7bbdd2a32`. Both APKs are publicly downloadable from GitHub Release v8.19.
- Host: about 2.2 GB free on `/`; avoid parallel full builds. Product remains in progress; this is a preview checkpoint, not final app acceptance.

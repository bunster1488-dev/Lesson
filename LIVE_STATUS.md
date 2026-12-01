# LIVE STATUS · Lesson · 1 Dec 2026

- **Candidate 8.26 (versionCode 27):** UI/functional audit fixes are grouped: theme-aware system-bar icons, non-clipping accessible accent grid, shorter Settings summaries, and a launcher widget that honors class-specific replacements/cancellations/early dismissal and refreshes after timetable edits. App fonts and structure are preserved; no glass added.
- **Verification:** 95/95 JVM tests pass; debug APK and Android-test APK assemble. No emulator/phone is connected, so this build has no fresh runtime screenshot or device UI acceptance.
- **APKs:** arm64 `outputs/Lesson-8.26-arm64-debug.apk` SHA-256 `0f9d15955a3eb2f6dbca2431452d31f085edd1f93cd979b267b1312a8e583289`; x86_64 `outputs/Lesson-8.26-x86_64-debug.apk` SHA-256 `9dbd8b241d464828ec42414968170da32b3e5cc02ef5d22e9533f6af78878b38`. Both ZIP integrity checks pass and both files are verified on [GitHub prerelease v8.26](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.26). Source commit `9d61499` is pushed to `main`.
- **Open acceptance:** current-device screenshots at phone and wide widths/large font; real Android 16/Redmi lock-screen and Live Update behavior. Other partial/absent features remain listed per the 82-part matrix.
- **Remaining Android effort:** previously estimated 100–190 focused engineering hours to full product completion (excluding Wear); the audit fixes do not imply all matrix features are complete.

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

## 8.35 watch-link diagnosis · 2026-12-01

- Lesson now distinguishes “Mi Fitness installed, but no XMS node exposed” from “Mi Fitness missing”; watch timeout names the XMS channel instead of asking for blind retries.
- README pairing instructions corrected to match a Mi Fitness-owned connection and document Xiaomi's third-party interconnect authorization requirement plus optional rooted MiWearBridge workaround.
- Built APK 8.35 arm64 and Wear RPK 0.2.6. APK signature matches the local RPK debug certificate. Production RPK signing is unavailable because no production certificate is configured; development RPK build succeeds.
- No phone or watch inspected, per user's instruction. Actual connection still requires XMS authorization/bridge and cannot be confirmed from source changes alone.

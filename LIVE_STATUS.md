# LIVE STATUS · Lesson · 1 Dec 2026

- Candidate 8.24 Preview, versionCode 25: debug APKs built locally for arm64 and x86_64; code committed as 995725b plus the progress-bar fix pending its commit.
- Verification: 93/93 JVM tests; main and Android-test sources compile and APKs assemble. API 36 UI run lost its emulator after 40/50 tests; fresh device rerun remains.
- Implemented: sick-day pause/recovery, whole-screen triple swipe, animated lesson digits, visual widget editor, attachments in AI chat, and a launcher widget with live countdown.
- Android 16 Live Update fix: correct promotion-settings action, removed disqualifying colorization/static end-dot, second-accurate progress, and low-wakeup five-minute background progress updates; actual OS promotion still depends on Android settings/OEM.
- No emulator is attached now; physical Redmi/keyguard acceptance remains open. 3.8 GB disk space remains.
- GitHub Release is still not published; this runtime has no GitHub write credential/connector. Remote latest observed before this work was v8.21.
- SHA-256 arm64: `584aad19fa24ac3c7a6043b75d3628d03c899405f38db5925bd81010e747d9ac`; x86_64: `4806a42143e2aafefc7b833999f73638212a330f1ef8cdf50f8c0a9298c9de20`.

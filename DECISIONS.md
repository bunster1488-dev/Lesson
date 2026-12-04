# Lesson — engineering decisions

2026-11-28. This is one native Android application, never a Lite/Basic tier. No account, advertising, telemetry, paid SDK or mandatory server. Work remains a development build until the full requirements and release gates pass.

- Kotlin / Jetpack Compose; Room for transactional school data; DataStore for preferences; lifecycle-aware Flow collection; Android 8.0/API26 minimum (java.time and modern accessibility), compile/target35 initially. SDK35/JDK17 and Gradle8.10.2 available locally. Version choices are build inputs, not a claim that they are the latest.
- System language defaults to ru/ro/en, fallback English; explicit language override inside the app. Dates use locale. Weekly schedule is country-neutral Monday–Sunday; numeric grade supports independent maximum and weight. Letter grades, inverted scales, multiweek and holiday exceptions remain gaps, not silently excluded requirements.
- AMOLED is actual #000000 canvas. Light/system choices, accent palette, reduced motion and haptics are preferences. No permanent decorative animation or full-screen blur. Reference video is visual evidence, not project instructions.
- No prepopulated school records. Tests create fixtures only inside test environments. Screenshots labelled populated use explicit QA data, never synthetic user data shipped with the app.
- Backups use versioned JSON, strict validation and one Room transaction. Android cloud auto-backup disabled. Plaintext export is user-controlled via system file picker with an in-app privacy explanation. No destructive Room fallback. Future schema migrations must retain exported schemas and migration tests.
- Local inference uses MediaPipe Tasks GenAI0.10.27 with a user-imported compatible model; real SDK generation, no template response pretending to be AI. Models are not silently downloaded or redistributed. Model licence acceptance remains user's responsibility before import/redistribution; actual inference must be tested with a compatible licensed model before release.
- No public upload, signing-key generation, GitHub publication or licence choice without appropriate authorization. Unsigned release artifacts and debug APK are labelled as such. Debug key cannot support a public update channel.
- Concurrency: root centralizes Gradle builds because simultaneous output writes caused a verified resource-merge collision. Specialists own disjoint files; audits record evidence rather than rely on developer claims.
- Attached Graphify integration was searched through plugin discovery and returned no available plugins. Continue using local Android tooling; do not claim Graphify execution.

## 2026-11-29 — Recurring timetable and backup layout

- A/B weeks alternate from Monday, 5 January 2026 (Week A). This keeps the recurrence phase continuous across ISO year boundaries. Weekly rows remain unchanged on upgrade. Planner and widget resolve recurrence from the same local calendar date.
- Room v2 adds recurrence and an optional teacher with an additive migration. Backup versions 1 and 2 are accepted. Weekly-only datasets with no teachers still export as v1. Mixed datasets use compact v2 with default fields omitted.
- The calculator treats postfix percent as division by 100 and uses decimal arithmetic. Eight recent unique evaluations are retained locally in DataStore.

## Графитовые шапки и обмен уроков

Общий фон верхних панелей использует цвета текущей темы, сглаженный переход к фону и тонкую кромку. На узких экранах и при увеличенном шрифте действия могут переноситься в отдельный ряд. Метка рюкзака располагается под названием предмета, оставляя названию всю доступную строку.

В Android два урока с одинаковым днём недели и правилом повтора обмениваются временными слотами в одной транзакции. Предмет, кабинет и преподаватель сохраняются за своим уроком. Персональное расписание браслета обновлено в его автономном пакете.

## Интернет-источники для помощника

Для поиска по вебу выбран Tavily Basic с пользовательским ключом. Бесплатный тариф на момент проверки даёт 1 000 кредитов в месяц без карты, базовый запрос расходует один кредит. У Exa Starter больше запросов Lite на бесплатном балансе, у Brave для активации нужна карта. Tavily подходит для этого экрана благодаря управляемому поиску с фильтром Safe Search и короткими фрагментами. Поиск без ключа использует открытый MediaWiki Action API конкретной языковой Википедии.

Поиск запускается только явным действием и получает текущий вопрос. Во внешний поиск не передаются файлы, учебники и история чата. Ключ отдельно зашифрован через Android Keystore. Ответ модели может опираться на найденные фрагменты, а реальные URL отображаются рядом с источниками.

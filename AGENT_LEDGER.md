# Actual agent participation

Only actual dispatched passes are counted. A source review is not a screenshot test. Final polish and release gates remain open unless explicitly recorded with evidence. Specialist reports live in docs/agent-NN.md. Root is Agent00 and implements shared integration, UI and build files.

| Role | Actual first dispatch | Evidence / files | Further participation |
|---|---|---|---|
| 00 Chief Orchestrator | Active throughout | build scripts, UI integration, DECISIONS.md, this ledger, central build logs | Ongoing |
| 01 Android Architect | Spawned android_architect | docs/ARCHITECTURE.md, docs/agent-01.md; toolchain inspection | Pass2 dispatched real lifecycle/persistence review |
| 02 Implementation Engineer | Spawned implementation before interrupted environment | data/Entities.kt, data/LessonDatabase.kt | Agent became unavailable after environment transition; root completed repository/UI. Cannot claim pass2 |
| 03 Product Designer | Spawned product_design | docs/DESIGN.md, docs/agent-03.md, official design research | Pass2 dispatched source review; pass3 pending visual QA |
| 04 Motion Engineer | Spawned motion before environment transition | ui/Motion.kt, docs/MOTION.md, docs/agent-04.md | Two further passes pending; agent unavailable after transition |
| 05 Visual Effects Engineer | Not yet launched | — | Pending |
| 06 UX & Accessibility | Not yet launched | — | Pending |
| 07 AI/ML Engineer | Spawned ai_ml | ai/*, docs/AI.md, docs/agent-07.md, real SDK symbol/compilation checks | Pass2 pending, actual model inference unverified |
| 08 System Integration | Launch attempted but tool rejected thread limit | No actual launch; do not count | Pending |
| 09 QA Engineer | Not yet launched | — | Pending |
| 10 Performance & Battery | Not yet launched | — | Pending |
| 11 Security & Data Integrity | Spawned security | data parser review + regression tests in progress | Pass2 pending |
| 12 Release Engineer | Not yet launched | — | Pending |
| 13 Independent Design Critic | Not yet launched | — | Pending |
| 14 Completeness Auditor | Not yet launched | — | Pending |
| 15 Excellence Supervisor | Not yet launched | — | Pending |

The session was explicitly interrupted and continued with a new tool/environment snapshot. The implementation/motion agents wrote real files before that interruption. Followup to implementation was rejected with `agent thread limit reached`; neither role is credited with work that did not happen. Three concurrent specialists plus root is the tool limit. Successful build alone is not a finished product.

## Live reconciliation after design correction and environment reset

The earlier table is chronological first-dispatch status, not final status. Confirmed substantive role passes now have individual records:

| Role | Actual substantive passes recorded | Current evidence / remaining gate |
|---|---:|---|
|01 Architect|2|docs/agent-01.md; lifecycle/preferences/form restoration implemented|
|02 Implementation|1 complete + replacement final pass running|Original data entities/DAO; replacement `/root/implementation_final` owns editor/draft/time validation and new tests; earlier interrupted polish dispatch not counted complete|
|03 Designer|3|Research, Theme correction, user-requested monochrome redesign; actual rendered final approval still pending|
|04 Motion|2|Original vectors + replacement `/root/motion_refinement` custom finger-following LessonDock; third rendered pass pending|
|05 Effects|2|API-compatible elastic surface + cached press reflection review; third rendered pass pending|
|06 UX|1|Adaptive calendar, full-date semantics and separate scroll states; final rendered audit pending|
|07 AI|2|Real SDK inference + bounded cited notes retrieval; actual compatible model execution still unverified|
|08 System|1|Reminders/widget; second dispatch interrupted before deliverable, not credited complete|
|09 QA|1 complete + final pass running|Room/Compose tests; replacement `/root/qa_final` adds actual PDF/dock/large-font tests|
|10 Performance|1|Cached analytics + debug emulator observations; final new dock assessment pending|
|11 Security|2|Strict parser + recovery readback/rollback and eight new tests; latest central execution pending|
|12 Release|2|Verified wrapper/signing/CI then SDK36 upgrade and exact CI SHA corrections; post-upgrade R8 build pending|
|13 Critic|1|Actual first screenshot audit; new monochrome/dock screenshots pending|
|14 Completeness|1|100+ requirements matrix with verified/missing/partial distinctions; final reconciliation pending|
|15 Excellence|1|Six actionable lifecycle/PDF/backup issues; final source/evidence audit pending|

Another observed tool environment transition removed all running sub-agents and /tmp processes/logs. Source files and XML test reports remained. New substantive passes are explicitly named replacements rather than fictitious continuations. Build cache metadata failure is recorded in artifacts/verification/build-04.log; isolated Gradle cache is used for build-05. This is not a ready-for-release endorsement.

## Lesson 7 recovery, 2026-11-29

Root recovered the existing project, ran the SDK 36 Gradle build and Android 15 suite, repaired R8 and reviewed the MediaPipe JNI callback binding. Root also implemented calculator navigation/arithmetic, full-screen PDF navigation, same-state backup preview and midnight rollover. The dispatched `pdf_export` specialist implemented native note PDF export and its instrumented regression. Verification records are under `artifacts/verification/lesson7-*.log`.

### Adaptive orchestration, 2026-11-29 EET

| Agent / role | Pass | Timing | Task and scope | Status / verification |
|---|---:|---|---|---|
| `/root/pdf_export` / PDF Engineer | 1 | Sources delivered by 12:20 | `LibraryScreen.kt`, `NotePdfExport.kt`, `NotePdfExportTest.kt`. Android native export and Unicode pagination regression | Delivered. Root corrected a lint constant and verified rendered/extractable Cyrillic and Romanian over multiple pages on API 35. A separate picker/provider round-trip remains open. |
| `/root` / Build and Release, QA | Recovery pass | 12:16–12:29 | Toolchain, R8 annotation inputs, JNI SAM retention, build, Android 15 checks, dock recording | Debug APK installed and launched. 41 JVM and 13 instrumented tests passed. Unsigned release built, callback DEX retention checked. Real model execution remains open. |
| `/root/timetable_recurrence` / Android Developer and Database Engineer | 1 for schedule recurrence | 12:30, initial 5–10 min, expected handoff 12:35–12:40 | Alternate week rules, teacher field, Room and backup compatibility, planner and widget | In progress. Root owns integration and executable verification. Next independent pass should focus on data migration and date edge cases. |

Dispatch follows current machine load and scope isolation. No lifetime dispatch quota applies. The unfinished role passes above remain open for future module work.

- `/root/timetable_recurrence` delivered at 12:33. Added shared date resolver, Room v2 auto-migration, backup v2 export with v1 import, editor/planner/widget integration, and three regression areas. Source passed the agent's SQL smoke check. Root started Gradle verification.
- `/root/pdf_export` began an independent QA/data-integrity pass at 12:33. Read-only review of recurrence, migrated rows, backup validation and locale paths. Expected handoff 12:35–12:38. No Gradle or emulator process assigned.
- Independent pass delivered at 12:33–12:34. Verified additive Room migration defaults and identified growth of legacy backups near the 10 MiB boundary. Root restored compact v1 output for legacy-only timetable data and made v2 write only populated recurrence/teacher fields. Regression covers legacy output and round-trip of mixed rows.
- 12:40–12:42. `/root/timetable_recurrence` independently audited parts 37–82 of the master specification, completed all 46 rows. Root integrated and verified continuous numbering 1–82 in `FEATURE_MATRIX.md`.
- 12:43–12:50. `/root/pdf_export` performed an independent typography QA pass and authored `TypographyTest.kt`. Root integrated the unmodified Manrope and Inter variable assets with their OFL licenses. Both roles and full sample strings passed narrow-column Android 16 testing at 200% for RU/RO/EN.

## Lesson 8 integration

- Timetable recurrence agent added date-wide cancellations, then implemented persistent LessCards decks, cards and four review ratings. Root integrated navigation, Room v4 and backup v4.
- PDF export agent independently reviewed dock and menu routing. Custom reduced-motion effects are disabled as before. Stock Material sheet transitions remain open for native reduced-motion polish.

## APK 8.8 · 30.11.2026

- Root implemented compact active-lesson focus screen, API 36 Live Update notification, first-run notification permission request and global Unbounded / Google Sans Flex typography. Unbounded and Google Sans Flex are local variable font resources with OFL notices; obsolete Manrope/Inter resources were removed.
- Targeted API 36 verification: compact/wide triple-swipe and disabled-state tests, active screen content/minimal navigation test, and Live Update notification privacy/countdown test passed. OCR + Room tests had passed earlier and were not repeated.
- APK 8.8 arm64 and x86_64 assembled and launched/tested on API 36. See `LIVE_STATUS.md` and `FEATURE_MATRIX.md`. Physical-device lock-screen and OEM promotion behavior remain unverified.


### 2026-12-03 · Drawer effect correction

- Agent00/root: shared progressive under-panel/exposed frost, smooth radius/coverage/density, matte composite base, API36 pixel regressions and exact APK8.66 verification.
- Agent05 replacement /root/drawer_render_review: one real scoped read-only rendering review,2 relevant source files + intermediate screenshots; found Android12 sharp-copy path and edge-detail defect. No files changed or tests run by the reviewer. Root applied the common-base fix to both paths and ran3 passing API36 tests; final arm64 physical/Android12 qualification remains open.

- Drawer density follow-up. `/root/drawer_translucency_review` completed one read-only rendering review of both blur paths and the pixel test. Identified the opaque base and the 95% tint as separate contributors, and recommended the previous tint and a stronger background visibility assertion. No agent edits or builds.

## Lesson iOS · 14 декабря 2026

- `ios_planner` перенёс планировщик, редактирование расписания, задания, оценки и импорт записей Android. Проверил пять сценариев ядра.
- `ios_study` перенёс библиотеку PDF/TXT, LessCards, LessCalc, распознавание формул и отправку выбранной PDF-страницы в чат. Проверил восемь сценариев ядра и отдельно проверил интеграцию ресурсов и навигации по исходникам.
- `ios_intelligence` перенёс чат с фото, Keychain, HTTPS-провайдеры и Smart Today. Проверил пять сценариев ядра до интеграции ссылки на страницу.
- Основной агент интегрировал навигацию, Lesson Fold, заметки, сканер дневника, системные сигналы и Lesson Live. Сгенерировал Xcode-проект и перепроверил 23 теста ядра Swift. Проверка Apple SDK и исполнение UI-тестов остаются открытыми.

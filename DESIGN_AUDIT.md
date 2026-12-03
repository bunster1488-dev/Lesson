# Lesson UI audit · 30 Nov 2026

## Screens observed on API 35 emulator

| Screen | Works | Needs attention |
|---|---|---|
| Today | First-run setup card is clear; scanner, settings and dock are easy to find. Unbounded title and Google Sans Flex body read consistently. | First-run empty state is clear. With a populated timetable, the rest-of-day card remains distinct from the schedule and assignments. |
| Planner | Month, Today, previous/next, week strip, search and closed-day action are distinct. Empty state points to adding a subject. At 130% system font, the first-subject action now fills the card and wraps safely. | Populated subject/time row was inspected; narrow widths, long localized labels and substitution states remain open. |
| Progress | Date filter and grade editing are available. Empty state now explains prerequisites and routes to subject setup before allowing grades. API 35 UI test confirms the path; wide 1920×1080 and 130% system font render without clipping. | Populated chart/history still need a screenshot pass. 200% font scale was checked: Planner scrolls and the first-subject action stays reachable without clipping; the left menu and Settings remain scrollable with labels and controls visible. |
| Menu | Separate left menu, readable icon rows and stable full-height sheet; all destinations remain available. | High row size means the list scrolls on small devices; verify final row reachability at increased font scale. |
| Settings | Appearance, accent, motion/haptics, quick access and quiet mode are grouped in a readable single column. | Explanatory copy is long on phone; consider shorter summaries with expandable details only if usability testing confirms the need. |
| LessCards | Empty state has one clear create-deck action and a centered graphite surface. | Populated review state and wide layout remain to inspect. |
| AI Engine | Primary remote action stays visible; provider fields are in an explicit disclosure. Local model section and import action are legible. | Real inference, populated RAG, model download and wide layout are unverified. |
| Calculator | Keypad uses consistent charcoal buttons, clear spacing and a prominent equals action. | Verify result and history states after real input. |
| Library | Search, assistant, textbooks and notes have clear section hierarchy and separate actions. | Populated textbook cards and long titles need a pass. |
| Diary scan | Cloud OCR consent, API key, local option and image actions are clearly separated. | End-to-end scan quality and result review remain outside visual verification. |
| Substitutions | Class/date context and typed replacement fields are visible; scan action is prominent. | Populated and cancelled-lesson states need a functional screenshot pass. |
| Home widget editor | Visibility, order handle and three size choices are visible on graphite cards. | Verify actual reorder persistence and wide layout. |
| Active lesson | Dedicated black focus view hides the dock/header. Source and existing Compose UI test specify subject, large countdown, progress, next lesson, break and remaining-count. | Fresh runtime screenshot was not obtained in this pass because AVD instrumentation crashed before tests started. |

## Cross-app checks

- Fonts remain Unbounded for headings and Google Sans Flex for body/labels; no font swap proposed.
- Theme uses opaque AMOLED black and charcoal surfaces; no liquid-glass material introduced.
- On Android 12+, the default “System accent” follows the wallpaper-derived Material palette; manual accent choices remain. Primary actions, selected dock capsule, and on-icon controls use the accent sparingly.
- Shared icon and button controls keep the press spring and add a 240 ms colored elevation glow after release. “Reduce motion” disables the glow and spring. This follows Apple's guidance for brief state-triggered symbol feedback, adapted to Android controls rather than copying SF Symbols or adding blur/glass.
- Dock selection lens now keeps a consistent 6 dp rest inset on all sides with a clearer 1.25 dp rim; the existing drag deformation remains. API 35 `DocumentAndDockTest#dockHasSeparateLeftMenuAndDraggingCommitsExactlyOneDestination` passed after this adjustment.
- API 35 found a real fatal exception when two tabs temporarily reused the same SaveableStateHolder key during a crossfade. Keys now use the full destination ID. `LessCardsNavigationTest` verified Today → Planner → Progress → Today and menu → LessCards: 2 tests, 0 failures. A separate transient Android System UI “not responding” dialog appeared during software-rendered AVD recovery; sampled package state identified Android System UI, not Lesson.
- AI provider configuration was visually opened, but not submitted against a live provider. Free quotas require provider accounts/keys except the experimental community gateway; no shared secret is embedded. Local model download requires a compatible device and live network validation.
- This pass used API 35 at 1080×2400 with the default font scale; Progress was also captured at 1920×1080 and centered correctly. API 36, physical Redmi/OEM, large-font accessibility, populated timetable/grades/AI screens, and a portrait/landscape pair remain to inspect.
- A real AI screen screenshot was captured; provider network flow and successful inference still need end-to-end validation.
- Main content previously ignored its 900 dp cap because `fillMaxSize` imposed a minimum width before `widthIn`. Reordered the container to center content inside a 900 dp maximum. Verified screenshots at 1080×2400 and 1920×1080: the wide layout is centered and bounded while the phone layout remains full-width.
- AI screen applies an 840 dp centered content cap; wide screenshot at 1920×1080 confirms the column is bounded. Phone content remains full width.
- API save UX: the key is cleared only after a successful encrypted save; saved state is explicitly explained and existing endpoint/model values are restored. API fields remain available during local model operations. A verified downloaded model now shows “Installed · ready to use” instead of another download button.
- LessCards empty state was visually checked on a 1080×2400 emulator; low-contrast title/back arrow was fixed. Its navigation UI test asserts the heading/action.
- The latest `LessCardsNavigationTest` run completed on API 35: 2 tests, 0 failures. Kotlin compile succeeds with the project's JDK 21. The host's default JDK 25.0.1 is not compatible with this Gradle/Kotlin stack, so build commands must select JDK 21.
- Permission prompt was shown on a fresh install and can be granted; initial setup prompt is one-time. Snackbar host is explicitly styled with opaque charcoal and the system accent to match the AMOLED theme. Progress empty-state UI test passed on API 35 and the first-subject editor opens from its action.

## Current visual direction

Keep the current hierarchy, fonts, black AMOLED background, charcoal panels and compact dock. Use one dominant action per empty state, align section spacing, and avoid decorative gradients, translucent glass and excessive outlined containers. Continue screen-by-screen review before final sign-off. Remaining broad audit scope: populated timetable/grades/AI, API 36 and physical Redmi/OEM behavior, narrow/wide paired layouts, and live provider inference.


## Audit update · APK 8.19

- Increased system font to 130% on the API 35 emulator and sampled Planner. The empty-state action previously extended beyond its card; it now uses the available width and allows its label to wrap. Rechecked the screenshot: the full label and outline remain inside the card. At 200% font, Planner remains scrollable and the action is reachable; menu and Settings labels remain legible as their pages scroll. Restored the emulator font scale to 100%.
- `ProgressEmptyStateTest`: 1/1 passed on API 35. `:app:assembleDebug` and `:app:assembleDebugAndroidTest`: successful using the bundled JDK 17. The host Java 25.0.1 is incompatible with this Kotlin toolchain; this is an environment selection issue.
- A separate app (`com.tilcayo.fat.dev`) surfaced during AVD recovery and was not confused with Lesson; audit screenshots were recaptured after explicitly launching `app.lesson`.
- Still open: populated grades/RAG, API 36 visual pass, physical Redmi/OEM behavior, live provider inference, and actual OCR/substitution results. The audit is not a claim that all application functionality has been completed.

## Full-screen pass · API 36 · 8.23

- Reviewed screenshots at 1080×2400 for Today with populated timetable/tasks, Planner with upcoming lesson and exam-break continuation, Progress with a recorded grade, menu sheet, Library, LessCards empty state, AI Engine and Settings. Also reviewed Progress at 1920×1080 (240 dpi): its content remains centered in a bounded column, while the dock spans the bottom safely.
- The black/graphite hierarchy reads clearly, outlined actions are distinct from filled primary actions, and Unbounded/Google Sans Flex remain consistent. Existing entry points and features are present. No glass or font substitutions were introduced.
- Corrected the stale design-system document, which still specified Manrope/Inter while the app uses Unbounded and Google Sans Flex.
- Runtime issue fixed during this pass: schedule cutoff had removed lesson N; substitution names had leaked across repeated occurrences; the last-lesson shortcut counted all timetable entries instead of the selected day's lessons; an overdue exam could be launched from the home exam tile; TXT imports escaped to another app.
- Live Update runtime on API 36 creates notification ID 4107 with `ONGOING_EVENT`, `vis=PUBLIC`, countdown and progress. Android leaves channel lock-screen visibility at `VISIBILITY_NO_OVERRIDE`, so the system's privacy preference is authoritative; Lesson preserves existing channel settings. This AVD has no enabled keyguard; lock-screen rendering must still be checked on hardware with the user's notification and privacy settings enabled.
- API 36 notification-shade screenshot confirms the small Lesson shield glyph is intact and the timer appears once, with the upcoming-lesson/break summary beneath it. Evidence: `docs/screenshots/8.23-notification-shade-api36.png` and `docs/screenshots/8.23-active-lesson-api36.png`.
- Remaining visual gaps: screenshots at 200% font size across the full screen set, populated LessCards review, a locally indexed book with actual remote visual inference, and lock-screen confirmation on Redmi Note 10 Pro / Project Infinity X.

- APK 8.19 arm64 SHA-256: `ddbd50359c9bf1bb4fc5cf91f6829a8651f459c7be1a42ab95b8a6688cbe9c93`; x86_64 SHA-256: `0d8a199a34ddbb27a146bf25c54949615e5119df662d26b02e9d56c7bbdd2a32`. Arm64 package installed and `app.lesson/.MainActivity` launched on API 35 without a fatal exception.


## Active-lesson gesture confirmation

- The gesture modifier is attached to the full active-lesson surface, listens at the initial pointer pass without consuming normal child input, and accepts three separate downward swipes. The Compose test `examQuickAccessAppearsOnlyAfterThreeDownSwipes` uses three different screen regions; the wide-screen test covers a larger viewport.
- The quick-access page contains the visible primary action `Сейчас контрольная`; the AI assistant is opened only after that action. The ordinary AI destination remains separate.
- `TripleDownSwipeCounterTest` passed 3/3 locally. The earlier instrumentation attempt crashed before discovery; a fresh single-AVD API 35 rerun on 1 Dec passed `examQuickAccessAppearsOnlyAfterThreeDownSwipes`, `tripleDownSwipeOpensQuickAccessOnWideScreen`, and `dockHasSeparateLeftMenuAndDraggingCommitsExactlyOneDestination` (3/3).

## Dock press/release detail · 8.20

- Marked dock capsule retains a 6 dp inset and a continuous edge. Added a short accent-colored rim pulse on tab release to match tactile feedback used by other Lesson controls; no backdrop blur, glass, or persistent glow. Reduced-motion setting suppresses the pulse.
- `:app:compileDebugKotlin`, all 85 JVM tests, and 3 targeted API 35 UI tests pass. Fresh 1080×2400 Today and Progress screenshots are in `docs/screenshots/`; the selected Progress capsule keeps an even inset and continuous border. Physical Redmi/OEM and API 36 checks remain open.


## Planner break helper · 8.21

- Fixed an unreachable continuation card: lesson context and completed-exam lookup now resolve for the selected date when it is today, including Planner mode. The break card still requires an upcoming next lesson and a same-subject EXAM due today.
- Added `examHelperCanContinueFromPlannerDuringBreakAfterExamLesson`; it asserts the card is visible and the callback receives the exact exam task and completed lesson.
- On API 35, all 4 focused UI tests pass: triple-swipe quick access, wide-screen gesture, break continuation, and dock drag/selection. All 85 JVM tests pass.
- Fresh 1080×2400 8.21 captures for Today and Progress are in `docs/screenshots/`. The selected Progress capsule's outer edge and inset are visually even; no geometry correction was needed.

## Library import, visual AI and lock-screen updates · 8.22

- Subject picker is full-width; API 35 scroll test traversed 24 rows and selected the final subject.
- Visual remote answers can include up to two locally matched rendered PDF pages plus RAG text. Images are only sent after explicit provider consent. Providers that reject image input fall back to text RAG.
- Temporary network/429/5xx failures retry with a bounded exponential delay; Stop cancels in-flight work or delay, Continue retries the stored question. Permanent credential/model errors report provider detail rather than retrying forever.
- Live Update uses public visibility, ongoing state, countdown and progress; API 36 eligibility test passes. Lock-screen display still depends on Android Live Updates permission, per-device lock-screen notification settings and OEM policy.

## UI and functional follow-up · 8.26 source review

- Reviewed the current source and the latest available API 36 screenshots. The screenshots are from 8.23, so they are reference evidence, not a fresh visual sign-off for this build. No emulator or physical device is attached in this workspace.
- Fixed Settings accent selection: seven swatches now wrap into centered rows at narrow widths instead of clipping the last color; each has a localized color name for accessibility. Quick-access, silence, and DND explanations were shortened without removing the controls or behavior.
- Fixed system status/navigation icon contrast to follow Lesson’s selected AMOLED/system theme rather than only the OS night mode. Unbounded headings and Google Sans Flex body text are unchanged.
- Fixed the launcher widget to use the same effective schedule resolver as the app, including school class, subject/room replacements, cancellations, and “go home after lesson N.” Subject/lesson edits and class changes now enqueue refreshes; background refresh keys include the effective timetable signature.
- 95/95 JVM tests pass. `:app:assembleDebug` and `:app:assembleDebugAndroidTest` succeed. Android-test APK compiles, but UI instrumentation was not run because no AVD/device is attached.
- Visual acceptance remains open for fresh screenshots at phone/wide widths and 200% font, plus lock-screen/notification behavior on the user’s Redmi Note 10 Pro / Project Infinity X. No glass effect was added.

## Android 16 follow-up audit · 8.24

- Calculator: expression field and full keypad remain readable; graphite action surfaces and consistent rounded outlines are retained.
- Diary Scan: cloud handwriting OCR disclosure is visible, including the Google project/key requirement, per-device scan cap and explicit photo-send switch.
- Substitutions: class and date scope, notice scanning, numbered occurrence and replacement fields are accessible in a vertical scroll container.
- Home Widget settings: widgets have individual visibility switches, order handles and Compact/Standard/Expanded choices.
- AI Engine: own provider keys/endpoints remain available while downloading/importing a local model; provider setup is clearly exposed as a separate flow. No built-in shared provider secret is claimed.
- Corrected localized lesson count wording in the home tomorrow summary.
- The emulator has no active keyguard; notification shade was inspected, while real lock-screen rendering remains an open device-level check.
- Android 16 promotion was rechecked against the official qualification list. The previous fallback turned colorization on, which disqualifies a Live Update; that fallback is removed and Settings now opens Android's actual notification-promotion settings action.
- Launcher home screen uses a real resizable Lesson widget. Its active lesson and break timers are native countdowns; timetable-state transitions refresh the widget without per-second background wakeups. Android launcher confirmation is still required to place it.
- The emulator disconnected during the broad API 36 run. The partial failures included stale expectations after the redesigned active lesson and one ambiguous `Today` selector; assertions were updated, but a fresh instrumented run is still required.


## Карточка «Сейчас урок» · 03.12.2026 · 8.65

Повторное замечание пользователя: оранжевая карточка и малоконтрастные подписи в Planner. Теперь сама карточка, индикатор, подписи и действие помощника монохромны при любом выбранном акценте. Использованы нейтральные роли surface/onSurface/onSurfaceVariant/outlineVariant, а для кнопки — surfaceContainerHighest/onSurface. Два пиксельных UI-теста с оранжевым акцентом прошли на API36; AMOLED/светлый снимки просмотрены. Скриншоты — `outputs/8.65/active-lesson-amoled.png` и `active-lesson-light.png`. Физическое устройство и полная дизайн-приёмка остаются отдельными проверками.


## Уточнение меню пользователем · 03.12.2026 · 8.66

Градиент общий под графитовой панелью и справа. По мере открытия увеличиваются площадь, радиус и матовость; в конце нужна примерно95% графитовая frost-поверхность почти на всём экране. Это заменяет прежнее требование держать матовость лицевой панели неизменной во время свайпа. Фоновые слои, а не текст и кнопки меню, получают изменение плотности. Резкий фон не должен проступать через прозрачные пиксели фильтрованного края; добавлена общая матовая основа. API36:3 адресных теста прошли; контраст диагностических полос у края падает до0.045, а широкие детали просвечивают. Реальные кадры QA-композиции — outputs/8.66/drawer-blur-{half,mostly-open,full}.png. Физическая дизайн-приёмка и Android12 fallback остаются открыты.

## Плотность меню после 8.67

Пользователь попросил вернуть прежнюю плотность панели и убрать плотную заливку справа. В AMOLED непрозрачность графитовой панели снова плавно меняется от 87% до 77% по её ширине. Справа графитовый оттенок достигает 9%, а радиус и охват размытия растут по мере открытия. Размытые формы страницы видны и под панелью, и справа.

## Визуальная деформация правого стеклянного градиента

По уточнению пользователя справа от границы меню фон слегка рефрагируется и горизонтально растягивается. Смещение AGSL связано с силой стекла и плавно затухает по ширине градиента. Эффект не применяется к левой панели меню. Стеклянная маска доходит почти до края экрана с длинным переходом, текст под ней остаётся сильно размытым, а крупные формы просвечивают.

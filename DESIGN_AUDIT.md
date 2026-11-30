# Lesson UI audit · 30 Nov 2026

## Screens observed on API 35 emulator

| Screen | Works | Needs attention |
|---|---|---|
| Today, first run | Black AMOLED canvas, Unbounded headline, clear primary action | Was almost empty; added first subject and class/substitution setup card. Recheck after onboarding changes. |
| Planner | Date/month navigation, week strip, search, closed-day action, first-subject empty state | Large unused vertical area on empty schedule; improve scanability and distinguish day controls from search. |
| Progress | Date filter, subject chips, add-grade entry point, explicit no-grade panel | Empty page remains visually sparse; inspect populated charts/journal and date-picker at narrow and wide sizes. |
| Menu | Readable grouped icon rows, functioning modal sheet, no glass/backdrop blur | Long list has uniform emphasis; assess grouping/scroll behavior on small screens. |
| LessCards | Empty state now explains the feature and gives one clear “Create your first deck” action on a charcoal surface | Active deck and review states still need a visual walk-through. |
| AI Engine | Provider, local model, RAG and prompt sections are visible in one scroll. On 1920×1080 the 840 dp column is centered and readable. | Long page still needs section hierarchy polish. Anonymous gateway is experimental; real inference and model download remain unverified. Model state now distinguishes verified installed files from download actions. |

## Cross-app checks

- Fonts remain Unbounded for headings and Google Sans Flex for body/labels; no font swap proposed.
- Theme uses opaque AMOLED black and charcoal surfaces; no liquid-glass material introduced.
- API 35 cold launch and tab changes observed; no app fatal exception in sampled logcat. A transient Android system “not responding” dialog appeared during software-rendered AVD recovery; after choosing Wait, app recovered and launched. Needs a repeatable cold-start performance investigation before calling it resolved.
- AI provider configuration was visually opened, but not submitted against a live provider. Free quotas require provider accounts/keys except the experimental community gateway; no shared secret is embedded. Local model download requires a compatible device and live network validation.
- API 36, physical Redmi/OEM, large-font accessibility, populated timetable/grades/AI screens, portrait/landscape pair remain to inspect.
- A real AI screen screenshot was captured; provider network flow and successful inference still need end-to-end validation.
- Main content previously ignored its 900 dp cap because `fillMaxSize` imposed a minimum width before `widthIn`. Reordered the container to center content inside a 900 dp maximum. Verified screenshots at 1080×2400 and 1920×1080: the wide layout is centered and bounded while the phone layout remains full-width.
- AI screen applies an 840 dp centered content cap; wide screenshot at 1920×1080 confirms the column is bounded. Phone content remains full width.
- API save UX: the key is cleared only after a successful encrypted save; saved state is explicitly explained and existing endpoint/model values are restored. API fields remain available during local model operations. A verified downloaded model now shows “Installed · ready to use” instead of another download button.
- LessCards empty state was visually checked on a 1080×2400 emulator. Its navigation UI test now asserts the new heading and action.
- UI tests `TypographyTest` and `HomeCustomizationTest` (2 cases) passed earlier on API 35. The latest targeted UI run is pending: this host now exposes JDK 25.0.1, which the project's Gradle/Kotlin stack rejects before tests start. API 36 and physical OEM remain untested.

## Current visual direction

Keep the current hierarchy, fonts, black AMOLED background, charcoal panels and compact dock. Use one dominant action per empty state, align section spacing, and avoid decorative gradients, translucent glass and excessive outlined containers. Continue screen-by-screen review before final sign-off.

# Lesson UI audit · 30 Nov 2026

## Screens observed on API 35 emulator

| Screen | Works | Needs attention |
|---|---|---|
| Today, first run | Black AMOLED canvas, Unbounded headline, clear first-subject action and class/substitution setup. Latest API 35 capture confirms the system accent is applied to primary actions and selected dock item. | Empty schedule still leaves substantial open space; populated Today needs a separate pass. Setup snackbar shortened and now waits for the Android notification prompt to close. |
| Planner | Date/month navigation, week strip, search, closed-day action, first-subject empty state | Large unused vertical area on empty schedule; improve scanability and distinguish day controls from search. |
| Progress | Date filter, subject chips, add-grade entry point, explicit no-grade panel | Empty page remains visually sparse; inspect populated charts/journal and date-picker at narrow and wide sizes. |
| Menu | Readable grouped icon rows, functioning modal sheet, no glass/backdrop blur | Long list has uniform emphasis; assess grouping/scroll behavior on small screens. |
| LessCards | Empty state explains the feature; header icon/text contrast is explicitly on-surface. Navigation and review persistence tests pass. | Active deck/review visual walk-through on small phone and wide screen remains. |
| AI Engine | Primary free gateway action and saved-provider state are visible first; optional provider presets, key links, HTTPS fields, consent and local model/RAG remain available in a disclosure. Targeted API 35 Compose test passed. | Real inference and model download remain unverified; populated prompt/RAG state and wide layout still need a visual pass. |

## Cross-app checks

- Fonts remain Unbounded for headings and Google Sans Flex for body/labels; no font swap proposed.
- Theme uses opaque AMOLED black and charcoal surfaces; no liquid-glass material introduced.
- On Android 12+, the default “System accent” follows the wallpaper-derived Material palette; manual accent choices remain. Primary actions, selected dock capsule, and on-icon controls use the accent sparingly.
- Shared icon and button controls keep the press spring and add a 240 ms colored elevation glow after release. “Reduce motion” disables the glow and spring. This follows Apple's guidance for brief state-triggered symbol feedback, adapted to Android controls rather than copying SF Symbols or adding blur/glass.
- Dock selection lens now keeps a consistent 6 dp rest inset on all sides with a clearer 1.25 dp rim; the existing drag deformation remains. API 35 `DocumentAndDockTest#dockHasSeparateLeftMenuAndDraggingCommitsExactlyOneDestination` passed after this adjustment.
- API 35 found a real fatal exception when two tabs temporarily reused the same SaveableStateHolder key during a crossfade. Keys now use the full destination ID. `LessCardsNavigationTest` verified Today → Planner → Progress → Today and menu → LessCards: 2 tests, 0 failures. A separate transient Android System UI “not responding” dialog appeared during software-rendered AVD recovery; sampled package state identified Android System UI, not Lesson.
- AI provider configuration was visually opened, but not submitted against a live provider. Free quotas require provider accounts/keys except the experimental community gateway; no shared secret is embedded. Local model download requires a compatible device and live network validation.
- API 36, physical Redmi/OEM, large-font accessibility, populated timetable/grades/AI screens, portrait/landscape pair remain to inspect.
- A real AI screen screenshot was captured; provider network flow and successful inference still need end-to-end validation.
- Main content previously ignored its 900 dp cap because `fillMaxSize` imposed a minimum width before `widthIn`. Reordered the container to center content inside a 900 dp maximum. Verified screenshots at 1080×2400 and 1920×1080: the wide layout is centered and bounded while the phone layout remains full-width.
- AI screen applies an 840 dp centered content cap; wide screenshot at 1920×1080 confirms the column is bounded. Phone content remains full width.
- API save UX: the key is cleared only after a successful encrypted save; saved state is explicitly explained and existing endpoint/model values are restored. API fields remain available during local model operations. A verified downloaded model now shows “Installed · ready to use” instead of another download button.
- LessCards empty state was visually checked on a 1080×2400 emulator; low-contrast title/back arrow was fixed. Its navigation UI test asserts the heading/action.
- The latest `LessCardsNavigationTest` run completed on API 35: 2 tests, 0 failures. Kotlin compile succeeds with the project's JDK 21. The host's default JDK 25.0.1 is not compatible with this Gradle/Kotlin stack, so build commands must select JDK 21.
- Latest screenshot was taken with the Android permission prompt dismissed: Today empty-state panel and dock remain clear; initial permission prompt no longer stacks with the setup message. The message is now shorter and auto-dismisses quickly.

## Current visual direction

Keep the current hierarchy, fonts, black AMOLED background, charcoal panels and compact dock. Use one dominant action per empty state, align section spacing, and avoid decorative gradients, translucent glass and excessive outlined containers. Continue screen-by-screen review before final sign-off. Remaining broad audit scope: populated timetable/grades/AI, API 36 and physical Redmi/OEM behavior, narrow/wide paired layouts, and live provider inference.

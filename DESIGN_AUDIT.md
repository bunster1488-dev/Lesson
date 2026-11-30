# Lesson UI audit · 30 Nov 2026

## Screens observed on API 35 emulator

| Screen | Works | Needs attention |
|---|---|---|
| Today, first run | Black AMOLED canvas, Unbounded headline, clear primary action | Was almost empty; added first subject and class/substitution setup card. Recheck after onboarding changes. |
| Planner | Date/month navigation, week strip, search, closed-day action, first-subject empty state | Large unused vertical area on empty schedule; improve scanability and distinguish day controls from search. |
| Progress | Date filter, subject chips, add-grade entry point, explicit no-grade panel | Empty page remains visually sparse; inspect populated charts/journal and date-picker at narrow and wide sizes. |
| Menu | Readable grouped icon rows, functioning modal sheet, no glass/backdrop blur | Long list has uniform emphasis; assess grouping/scroll behavior on small screens. |
| AI Engine | Provider fields, clipboard paste, provider signup links, local-model import and device gating are visible; emulator reports 2.4 GiB RAM and correctly gets no Qwen recommendation | Provider form, model manager, RAG toggles and chat are stacked in one long screen. The anonymous cloud option is experimental and needs a real connectivity check; compact the configuration hierarchy without hiding local/free choices. |

## Cross-app checks

- Fonts remain Unbounded for headings and Google Sans Flex for body/labels; no font swap proposed.
- Theme uses opaque AMOLED black and charcoal surfaces; no liquid-glass material introduced.
- API 35 cold launch and tab changes observed; no app fatal exception in sampled logcat. A transient Android system “not responding” dialog appeared during software-rendered AVD recovery; after choosing Wait, app recovered and launched. Needs a repeatable cold-start performance investigation before calling it resolved.
- AI provider configuration and local model downloader were not yet visually walked end-to-end in this pass. Remote free quotas require provider accounts/keys; no shared secret is embedded. Local model download currently has a public no-account entry point for eligible devices.
- API 36, physical Redmi/OEM, large-font accessibility, populated timetable/grades/AI screens, portrait/landscape pair remain to inspect.
- A real AI screen screenshot was captured; provider network flow and successful inference still need end-to-end validation.
- Main content previously ignored its 900 dp cap because `fillMaxSize` imposed a minimum width before `widthIn`. Reordered the container to center content inside a 900 dp maximum. Verified screenshots at 1080×2400 and 1920×1080: the wide layout is centered and bounded while the phone layout remains full-width.
- AI screen now applies an 840 dp centered content cap; compile succeeded. A separate wide AI screenshot after this cap still needs capturing.
- UI tests: `TypographyTest`, `HomeCustomizationTest` (2 cases) passed on API 35. `LessCardsNavigationTest` failed at its first menu click with “No compose hierarchies found”; reproduce with a stable foreground activity before changing navigation.

## Current visual direction

Keep the current hierarchy, fonts, black AMOLED background, charcoal panels and compact dock. Use one dominant action per empty state, align section spacing, and avoid decorative gradients, translucent glass and excessive outlined containers. Continue screen-by-screen review before final sign-off.

# Lesson UI audit · 30 Nov 2026

## Screens observed on API 35 emulator

| Screen | Works | Needs attention |
|---|---|---|
| Today, first run | Black AMOLED canvas, Unbounded headline, clear primary action | Was almost empty; added first subject and class/substitution setup card. Recheck after onboarding changes. |
| Planner | Date/month navigation, week strip, search, closed-day action, first-subject empty state | Large unused vertical area on empty schedule; improve scanability and distinguish day controls from search. |
| Progress | Date filter, subject chips, add-grade entry point, explicit no-grade panel | Empty page remains visually sparse; inspect populated charts/journal and date-picker at narrow and wide sizes. |
| Menu | Readable grouped icon rows, functioning modal sheet, no glass/backdrop blur | Long list has uniform emphasis; assess grouping/scroll behavior on small screens. |

## Cross-app checks

- Fonts remain Unbounded for headings and Google Sans Flex for body/labels; no font swap proposed.
- Theme uses opaque AMOLED black and charcoal surfaces; no liquid-glass material introduced.
- API 35 cold launch and tab changes observed; no app fatal exception in sampled logcat. A transient Android system “not responding” dialog appeared during software-rendered AVD recovery; after choosing Wait, app recovered and launched. Needs a repeatable cold-start performance investigation before calling it resolved.
- AI provider configuration and local model downloader were not yet visually walked end-to-end in this pass. Remote free quotas require provider accounts/keys; no shared secret is embedded. Local model download currently has a public no-account entry point for eligible devices.
- API 36, physical Redmi/OEM, large-font accessibility, populated timetable/grades/AI screens, portrait/landscape pair remain to inspect.

## Current visual direction

Keep the current hierarchy, fonts, black AMOLED background, charcoal panels and compact dock. Use one dominant action per empty state, align section spacing, and avoid decorative gradients, translucent glass and excessive outlined containers. Continue screen-by-screen review before final sign-off.

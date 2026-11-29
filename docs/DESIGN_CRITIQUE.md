# Independent design critique — Agent13

## Pass1 evidence, 2026-11-28

Inspected actual emulator screenshot `screenshots/01-today-empty.png` at1080×2400 and extracted attached reference frames02/17/30. Read actual current UI source. This screenshot predates neutral secondary surface roles, adaptive date controls, and some source changes; findings distinguish rendered evidence from source inference. No motion recording, light-theme render, populated screen or200% text render was available in this pass. No design-ready or animation-quality claim is made.

The strongest parts of the rendered first APK are a true black canvas, clear foreground contrast, restrained single accent and readable time/date hierarchy. The result still needs product-specific density and action placement work. The reference video's pill navigation is a useful spatial cue; its shop content, images and particles are not a requirement for a school organizer.

## Ranked findings

| ID | Severity | Actual evidence | Concrete correction | Verification |
|---|---|---|---|---|
| D13-01 | High | Screenshot: floating plus covers the inline Assignments Add action near y1900. `LessonApp.kt` always supplies FAB; scroll sections place right-aligned Add on the same trailing edge. | Give the primary action one deliberate place. Prefer a compact header add button/docked action outside scroll content, or remove redundant section add controls where FAB overlaps. Extra bottom padding alone does not prevent overlap at intermediate scroll positions. | At each scroll position, all trailing actions and task menu targets remain visible and independently tappable; check360dp and200% font. |
| D13-02 | Medium | Screenshot: first launch spends roughly310dp on one welcome card after a full calendar, then exposes empty Timetable and Assignments headings plus multiple Add routes although no subject exists. Source retains these sections. | When subjects are absent, focus Today on one subject CTA and concise setup sequence; suppress irrelevant empty section headings until there is data or a deliberate empty action. Preserve full functionality via the main add menu. | Fresh install has one obvious next action, fits comfortably without an orphaned heading above nav, and no task path silently discards typed work. |
| D13-03 | Medium | `EmptyPanel` hardcodes a book icon for Today, Progress and Library. Repeated identical container/icon structure weakens destination identity. | Accept a destination-specific vector or use quieter inline empty state for secondary sections. Progress should use a real result/trend motif; onboarding should relate to timetable setup. | Compare all empty destinations side by side; each explains its purpose without relying solely on heading text. |
| D13-04 | Medium | Source: Today and Planner share one `selectedDate`, while header always says Today and prints actual current date. A day chosen in Planner can leave Today's content showing another date. | Keep Today anchored to the device date, or explicitly title selected date and show a clear return-to-today state. | Select a past date in Planner, switch to Today; heading and displayed lessons agree. |
| D13-05 | Medium | Source: lesson time is only an HH:MM text field; grade invalid value/max/weight and ISO date disable Save without contextual correction text. Date picker exists but initial date appears machine-formatted. | Add a native time picker alongside editable time; show localized date summary; provide specific inline errors after interaction. Keep raw input as an accessible alternative. | Enter24:00,0 max,negative weight and impossible date; user can identify and fix each field without guessing. |
| D13-06 | Medium | Source: a new assignment with no subject has Add subject replace the original editor, losing entered task context. | Nested subject creation should return to the retained original draft with new subject selected, or establish the subject prerequisite before opening editable fields. | Enter assignment text, create subject, return: text and chosen date remain. |
| D13-07 | Low | Rendered week cells occupy close to100dp height while the nav also uses large selected pill. Both dominate a sparse first-launch screen. | After populated screenshots, consider tighter date vertical spacing (while retaining48dp minimum target) and make selected nav proportions slightly quieter. Avoid globally shrinking text. | Compare before/after at411dp; timetable should be visible sooner without sacrificing date clarity. |
| D13-08 | Pending render | Bottom labels use11sp and maxLines2; Russian Library and Romanian labels may wrap at200%. Long subject/grade journal row metadata competes with menus. | Render ru/ro/en at360dp and200%, adjust nav adaptation and stack row metadata where necessary; do not force single-line truncation of core subject text. | Actual screenshots and TalkBack scan; no source-only pass accepted. |

## Findings already addressed in current source

- Purple selected filter in the first screenshot is stale: Theme now defines secondaryContainer/secondary and all surface roles. Verify by rebuilding; do not repeat this as an unfixed current-code bug.
- Month/week controls now split at small width or fontScale>1.2; day targets are48dp and full-date semantics exist. Screenshot does not verify this new branch.
- Progress selected subject with no grades now displays an em dash rather than fabricated0%; no further bug claim for that old issue.
- Subject deletion with linked-data confirmation is present in current editor integration.

## Motion limits

A still screenshot cannot establish whether animation feels wooden, drops frames, or cancels naturally. Source confirms finite spring icon geometry and elastic nav press, but tab destination bodies still switch without a designed content transition. Pass2 should inspect a recording of rapid tab switching, day selection, completed-task changes/undo, sheet interruption and reduced motion. No claim that reference blur or elasticity has been reproduced.

## Pass2 gate

Inspect actual rebuilt empty/populated Today, Progress, Library, editor and settings in light/AMOLED, ru/ro/en at360dp plus200% font; record which IDs were fixed and which remain. Do not approve full product design on the first empty screenshot.

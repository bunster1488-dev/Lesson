# Lesson UX & accessibility

## Agent 06 — pass 1, source audit and implementation (2026-11-28)

The current implementation was read directly. This pass did not manipulate the emulator, execute Gradle, or claim TalkBack/device verification.

Implemented in `PlannerScreen.kt`:

- Month and week navigation move to two rows below 360dp content width or above 1.2× font scale. The month receives full width in this layout; the Today action and previous/next controls keep independent targets.
- Day cells have a true 48dp minimum width, rather than relying on expanded invisible touch padding between adjacent controls. They grow with font scale and scroll horizontally when all seven no longer fit.
- Each date is one selectable semantic item with a full, localised spoken date; short weekday/date Text nodes are decorative to prevent duplicate TalkBack speech. Current day also exposes a text state description. Selection remains a native selected RadioButton semantic state.
- Timeline time gutter grows with font scale to avoid clipping HH:MM at 200%. Lesson/assignment editor targets have explicit 48dp minimum height.
- Today and Planner maintain separate lazy list and assignment-filter state; Planner search no longer changes Today content. Date-picker visibility uses saveable state.

### Integration requirement

`rememberSaveable` preserves rotation/process recreation while a composable belongs to the saved subtree. To preserve positions after visiting Progress or Library, the root must retain screen state via `rememberSaveableStateHolder().SaveableStateProvider(destinationKey)`. Today/Planner may use the same `planner` group key because the shared renderer owns two separate list states. Distinct other destination keys retain their own filters/scroll positions.

## Other source findings sent to root

1. **Settings/AI switches need spoken labels.** Switches are currently trailing siblings of their visual labels. Add label semantics directly or make the whole labelled row toggleable with the Switch `onCheckedChange=null`; avoid two actionable duplicate nodes. Applies to Reduce motion, Haptic feedback, and GPU acceleration.
2. **Numeric form validation must explain disabled Save.** Grades beyond maximum, zero/negative weight, invalid duration and midnight overflow disable Save but several have no explanatory supporting text. Show a localised actionable reason. The start-time field already models this well.
3. **Subject-required flows should preserve the original draft.** Replacing the editor with Add subject currently drops assignment text/draft. Prefer a nested creation step and return to the original form, or keep dependent form disabled until subject creation completes.
4. **Large grade values deserve width adaptation.** Progress rows hold weighted subject title, a fixed value string and 48dp menu in one row. Long subject names wrap, but a very large valid grade/max can occupy nearly the whole row. Stack grade metadata on narrow/large-font layouts or constrain supported scale lengths with a clear requirement.
5. **Bottom nav label scaling and screen-title wrapping remain visual gates.** The selected four labels use 11sp and two lines. Verify Russian/Romanian 200% on320/360dp; do not replace full labels with unexplained icons.
6. **Saved draft size is bounded but still large.** Note text may reach200k chars and is stored in saveable state alongside entity data. Test Bundle size at process recreation; prefer durable Room drafts for long study notes rather than relying on activity state capacity.

## Verification matrix still required

Use actual screenshots and UI interactions, not source inference:

| Setup | Required states |
|---|---|
| 360dp,100% text,en,AMOLED | Empty Today; populated timeline; all assignment filters; calendar month picker |
| 320dp,200% text,ru/ro | Month and week navigation; date-cell swipe; long subject; time gutter; bottom nav |
| 360dp,200% text,light | Invalid and valid lesson/grade forms; keyboard and Save visibility; settings switches |
| TalkBack | Full date/selection/today announcement; checkboxes; labelled switches; error reading/focus order |
| Rotation/process recreation | Partially edited form; selected date; separate Today/Planner positions; return from Progress/Library |
| Keyboard/system Back | Focus order; calendar and editor dismissal; dirty form guard; undo reachability |

No accessibility-complete claim is justified before those gates pass.

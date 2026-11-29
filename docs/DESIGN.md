# Active correction — 2026-11-28

The user rejected the first screenshot. `DESIGN_AUDIT.md` supersedes the original direction below. Source implementation is in progress; final screenshot and motion approval is absent.

## Reference reinspection and compact composition
Inspected the full extracted contact-sheet and frames 17/30 again. Useful reference properties: true black canvas, flat near-neutral panels, short compact rows, disciplined 8–12dp spacing, white active controls and quiet grey metadata, navigation floating above black. The blurred customization sheet is local; the background is not a permanently blurred app. A contact-sheet indicates sequence states but does not prove spring/inertia quality; recordings still need inspection.

- Default primary is neutral #E7E7E9 over #000000, with #121214 surfaces. No green-tinted supporting roles or white/green giant hero. White/grey leads; six optional user accents remain in settings. Subject colour defaults grey and can be changed independently.
- Header: 28–30sp semibold title, metadata 12–13sp; horizontal padding 20dp. Small header actions occupy explicit 48dp targets. No greeting hero or large decorative illustration. Empty onboarding uses a compact two-line action row (~100–130dp), not a viewport-dominating marketing panel.
- Today above fold: title/date; compact chosen-date/week controls when useful; current lesson panel with 20–24sp subject, 13sp time/location and optional slim progress. Timeline section follows within ~16dp. Timeline row uses 52–64dp minimum height, exact time + subject + room + actions. Adjacent sections separated by 20dp, not multiple nested cards.
- Planner remains calendar-first: month/Today at one level, arrows in a separate compact row if font size needs it. 7 day cells approx 48x64dp; selected day uses white fill and dark text, inactive day minimal neutral surface. Search and filters are compact and only appear where useful. Empty schedule offers an inline add action; it does not repeat the same large onboarding card.
- Assignments: readable text and due metadata, completion at the leading edge, menu trailing. Show overdue in words plus restrained error colour. Empty message is one quiet line. Subjects become a compact management row/list below work, not a second visual hero.
- Bottom navigation: separate circle LEFT (menu) + separate three-destination pill RIGHT (Today / Planner / Progress). Library, settings and add actions live in the menu. At 360dp circle 52–56dp, 10–12dp gap, pill fills remaining width; baseline gap above system bar 10–12dp. Labels visible or accessible; targets never overlap. Selected indicator should stay low contrast grey unless optional accent enabled. No FAB over content.
- On 200% font sizes allow wrapping/vertical growth and use horizontal date scrolling; compact design must never mean clipping.
- Motion/effects engineers own individual vector icon animation, dragged indicator deformation and bounded local glass; these require actual rapid-interaction recording, not only source review.

Theme implementation correction: all default surface, inverse, secondary and tertiary roles are neutral. Primary-container colours are opaque blends, so contrast and overlay behaviour no longer depends on whatever lies underneath. Inverse actions use the correct opposite-theme accent for readability. A neutral swatch plus six colours is exposed through the existing palette-driven settings.

---

# Original proposal retained as decision history (superseded where conflicting)

# Lesson — product design direction

## Intent
A calm school command centre, not a dashboard of coloured tiles. Hierarchy comes from typography, time, and restrained subject colour. The user's real school data is the only content: never preload fictitious lessons, grades, or assignments. Empty screens teach one concrete next action.

## Visual language
- AMOLED: canvas #000000, elevated surface #14171B, inset surface #0A0C0F, separator #272D35, primary text #F4F6FA, secondary #AAB4C2. Accent #BCED8F (fresh green), accent text #17310A. Subject colours are narrow rails/dots, not large rainbow cards.
- Light: canvas #F7F8F4, surface #FFFFFF, inset #EDF0E8, separator #D5DBD0, primary #172016, secondary #53604F, accent #385F22, accent text #FFFFFF.
- System sans typeface avoids network/font licence/dependency costs. Screen title 34sp semibold, hero time 46sp light with tabular numerals, section 20sp semibold, body 16sp, metadata 13sp. Text scales with system settings. Do not fix height for text containers.
- Horizontal rhythm 20dp compact / 32dp expanded. Space 4/8/12/16/24/32dp; separators rather than nested cards. Panel corners 24dp, compact chips 14dp. Primary action is solid accent, secondary action tonal or text.
- Outline icons 24dp, minimum control target 48dp. Use consistent icon geometry; no emoji as functional icons. Decor can be vector art with no semantic meaning.

## Navigation and core screens
Four persistent destinations: Today, Planner, Progress, Library. Settings reachable in title bar, AI available as a clearly named Library section and contextual action. Under 600dp: bottom navigation with labels; above: navigation rail and max-width readable panes. Preserve each destination's scroll and selected date.

Today: small localised full date; large "Today"; selected-day strip with a Today return control; next/current lesson as one dominant panel with actual time and room. Schedule is a vertical timeline, chronological, number/time on left and subject on right. Upcoming homework is a simple separated list with large completion target and due date. If no schedule: "Your school day starts here" + Add lesson. Never show synthetic "0% productivity" charts.

Planner: day/week selector, month/year button opening date picker, date strip with weekday and date, previous/next controls and Today. Long weekday names may use locale narrow forms; full dates remain accessible. Subjects and repeating timetable are managed explicitly. Add action opens type chooser (lesson / assignment / grade). Search searches real titles, subjects, notes; active filters are visible and removable. Empty search differs from empty data.

Progress: subject rows containing grading scale label, calculated average only when meaningful, sample count, trend from real values. Tap subject for dated grades and notes; add/edit/delete and undo. Allow custom min/max and higher-is-better policy, never assume 1–5. No fabricated improvement advice. Charts have a textual equivalent.

Library: imported local documents and study notes, search and import. Show document name, type, size, availability; no fake textbooks. Permission-denied/cancelled import preserves state. AI entry states supported engines and downloaded model size before inference; no "AI" claim for static templates. Preparation material links to source and subject.

Settings: Appearance (System / Light / AMOLED), accent, reduced motion, haptics; Language (System / Русский / Română / English); School (week start, active days, grading scales); Data (export/import backup with clear preview and overwrite confirmation); Automation permissions are requested at the point of use with current status. AI, updates and privacy have clear status.

## Editing and data safety
Full-height sheet for short forms, full screen for long content. Required fields carry clear labels; use appropriate date/time picker and keyboard. Save enabled only for valid, changed values; field error explains correction in localised language. Closing a dirty form prompts discard. Focus first invalid field. Support IME insets and scroll fields above keyboard. Tapping Save repeatedly must create only one record. Save failure leaves the form intact and offers retry. Delete shows an actionable Undo snackbar; irreversible backup replacement requires preview + explicit confirmation. Completed assignments are retained and filterable, not discarded.

## Localisation and accessibility
System locale selects ru/ro/en resources; date/time formatting follows locale, not hardcoded strings. Romanian diacritics must render. Full English names are not assumed shorter than Russian. Avoid uppercase letter-spacing for sentence text. Larger text wraps without clipping; at 200% use stacked metadata and horizontally scrollable date strip. TalkBack semantics include lesson time, subject, room and status; decorative icons omitted. Selected day/nav and completion are announced. Do not communicate overdue/grade meaning with colour alone. Primary and secondary text should meet WCAG contrast; verify numeric contrast from actual final colours. Keyboard/Back dismisses overlays before leaving screen. Focus order follows visual order.

## Motion direction
Use one spring family: navigation indicator / date selection damping 0.78 stiffness 450; panels damping 0.88 stiffness 300; press deformation 0.97 scale and slight corner relaxation damping 0.7 stiffness 700. All are interruptible and settle quickly. Date timeline layout changes use placement animation; completion check stroke draws before row settles; Undo restores original spatial location. Animate meaningful state, not every visible item on every recomposition. Small active icon detail (clock hand, check stroke, graph rise) is preferable to rotating entire icons. Reduced motion replaces large translations with instant state changes or short opacity; system animation scale is respected. No permanent ambient loops. Blur only local and optional with opaque fallback; content contrast never depends on blur.

## Review gates
1. Render real empty + populated Today, Planner, Progress and settings at 360dp and 200% text.
2. Verify all bottom-nav labels fit Russian/Romanian and TalkBack names.
3. Record date selection, completion/undo, add/save/error, theme change; check interrupted animations.
4. Inspect light/AMOLED contrast and consistency; audit clipping and huge touch gestures.
5. No design-ready claim until screenshots have actually been inspected.

## Primary references researched 2026-11-28
- [Material motion physics](https://m3.material.io/styles/motion/overview/how-it-works): current guidance distinguishes spatial and effects springs. Lesson adopts coherent restrained spatial springs rather than copying every expressive effect.
- [Android Compose accessibility codelab](https://developer.android.com/codelabs/jetpack-compose-accessibility): minimum 48dp interactive targets and semantic treatment.
- [Compose scalable content](https://developer.android.com/develop/ui/compose/accessibility/scalable-content): scale-aware layout and testing across system font/display settings.

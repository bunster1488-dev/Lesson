# Lesson motion system

Pass 1, Agent 04, 2026-11-28. This describes implemented icon motion and explicit integration requirements, not device-verified polish.

## Implemented

`LessonNavIcon(index, selected, reducedMotion, modifier)` draws a consistent 26dp outline family with 1.8dp rounded strokes. Icons are decorative; their navigation parent must supply a localized label, selection semantics, and at least 48dp target. Today advances its minute hand, Planner flexes rings and extends agenda marks, Progress grows individual bars from their baseline, Library lifts page outlines. A state spring (damping .78, stiffness 450) drives each geometry; rapid selection changes retarget the current motion. There is no permanent loop, blur, bitmap, shader, fixed frame rate, or blocking work. Reads happen in Canvas draw callbacks.

Reduced motion uses `snap()`; Compose finite animations also use the platform duration-scale clock. Selection meaning must also remain visible through text/shape, independent of the motion. Selected-state icon color comes from LocalContentColor.

## Integration and further passes

- Use matching spatial spring for selected navigation surface and date selection.
- Press surfaces should compress very slightly (.97), widening about 1% to conserve apparent volume, then release with damping .72/stiffness 700. Do not deform text input or large body text.
- Completion feedback should draw check stroke then move the changed row through a placement animation. Undo restores the original ordered slot, and selected-state semantics must announce completion immediately.
- Do not delay database mutation until an animation finishes. Motion depicts the resulting state and remains interruptible.
- Large navigation translations and blur are disabled under reduced motion. Avoid overshoot across screen edges and no continuous sparkle/background animation.
- Haptics only on deliberate completed actions; user toggle and platform policy must be respected.

## Sources researched

- [Android Compose animation customization](https://developer.android.com/develop/ui/compose/animation/customize): spring retargeting preserves velocity; stiffness and damping control physical response.
- [Android Compose animation quick guide](https://developer.android.com/develop/ui/compose/animation/quick-guide): prefer draw-phase reads/graphicsLayer for per-frame work rather than layout/recomposition.

## Verification still required

Compile against resolved dependencies; actual screenshot and interaction capture; rapid tab reversal; system animator scale 0; app reduced-motion toggle; low-end device frame timing. No measured smoothness claim is made yet.

## User-directed dock redesign — implemented pass 2

`LessonDock(selected,onSelect,onMenu,reducedMotion)` now owns visual navigation only. Its API takes logical indices0 Today,1 Planner,2 Progress; -1 means Library/menu destination. Root must replace the old four-tab bar and map menu items to real destinations. The dock reserves bottom navigation insets through Scaffold; it is not an overlay over list actions.

Menu circle is physically LEFT, separate from the right floating three-tab pill. Each control preserves its unscaled layout target. The lens follows horizontal finger drag after touch slop, applies bounded edge resistance, and resolves the closest projected tab using pointer velocity ×75ms. Child tap is cancelled once dragging claims the gesture; one destination is committed only at release. A velocity-seeded spring(.72/430) settles from the exact finger displacement. Fast taps retarget the same Animatable and preserve current velocity. Lens width stretches from actual spring velocity, height compresses as pressure grows, and a spring(.68/620) recovers its volume.

The clock hand, calendar rings/agenda strokes, chart bars and menu strokes animate their own vector geometry. No whole-glyph spin and no permanent loop. A local specular rim/inner reflection produces a restrained optical lens against an opaque surface on API26; this is NOT implemented backdrop blur and must not be described as such. Reduced motion disables drag tracking and deformation and snaps indicator changes. App labels remain visible and all destinations retain native selection semantics; large-font labels wrap to two lines, TalkBack gets the full untruncated localized label.

Reference research was reused. Contact sheet plus 16frames at8fps over12–14s were visually inspected; no precise reference damping/framerate can be inferred from that recording. Central compile/device evidence and final pass3 remain open.

## Lesson 8 dock pass

The indicator deforms from velocity during drag and the release spring. The three glyphs animate a clock hand, calendar details and a staggered chart. The menu button tracks sheet-open state and the rows enter with staggered transforms. The lens uses local lighting and shape deformation. The Material sheet itself retains platform transitions, including when the app's custom motion is reduced.

References reused: [Material motion physics](https://m3.material.io/styles/motion/overview/how-it-works) and the Compose documentation above.

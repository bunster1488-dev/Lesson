# Lesson visual effects

## Agent05 pass1 — researched and implemented

2026-11-28. The attached video is reference evidence only: local glass-like navigation/sheets is useful, but large blurry layers would reduce legibility and consume extra buffers. Lesson keeps opaque AMOLED/light panels with one restrained edge reflection and an elastic press response.

`ui/Effects.kt` provides:

- `Modifier.lessonElastic(interactionSource,reducedMotion,enabled)` for existing selectable/clickable controls. Feed the same MutableInteractionSource into both the modifier and control. It does not intercept pointer input or change control semantics. Composition creates a finite interruptible spring (.73 damping,700 stiffness); animated values are read inside graphicsLayer. Press compresses y by2.8% and expands x by1.2%; release can overshoot by a bounded fraction. Layout dimensions remain unchanged.
- `ElasticSurface(modifier,reducedMotion,onClick,content)` is an opaque 24dp-radius pressable panel. Minimum48dp layout, native Button role, cached diagonal edge brush; no per-frame gradient/path allocation or ambient loop. In reduced-motion mode the layer remains unscaled. Existing Compose clickable handles movement cancellation, keyboard and TalkBack actions.

System animator-duration scale is respected by Compose finite animations. The app preference snaps the response. A graphic edge is decorative, never relied on for text contrast. The default surface is not a primary CTA; use theme primary when implementing a primary action.

## Technology choice and compatibility

- graphicsLayer transformations work at Lesson's API26 baseline. Lambda property reads avoid recomposition/layout on every frame.
- RenderEffect is available Android12/API31+. A true backdrop requires capturing the correct background, bounding the layer, and maintaining an opaque readable fallback. A blur applied to the panel itself would blur its text; do not add it for appearance alone.
- RuntimeShader/AGSL starts Android13/API33. It can support future local distortion, but shader-heavy effects need real GPU/frame-time evidence and cannot be mandatory for core interaction.
- Apple Liquid Glass is inspiration for local material response, not a promise of identical iOS rendering. Large translucent surfaces and permanent highlights are deliberately avoided on school text.

## Verification status

Source implementation and API availability research completed. No Gradle build run by Agent05 (orchestrator owns builds). No screenshot/frame-rate claim. Parent integration and compiler/device checks required; passes2/3 remain pending.

## Primary references

- https://developer.android.com/develop/ui/compose/graphics/draw/modifiers — cached graphics and layer property lambdas.
- https://developer.android.com/develop/ui/compose/animation/quick-guide — finite spring velocity/interruptibility and drawing-phase performance.
- https://developer.android.com/reference/kotlin/androidx/compose/ui/graphics/layer/GraphicsLayer — RenderEffect platform support.
- https://developer.android.com/develop/ui/views/graphics/agsl — AGSL introduced Android13.
- https://developer.apple.com/design/human-interface-guidelines/materials — semantic/adaptive material use, not a whole-screen imitation requirement.

## Agent05 pass2 — dock integration and cache refinement

Inspected actual `LessonDock.kt`, current menu backdrop-blur gate and reference contact-sheet. The dock now has an opaque moving lens plus local specular rim; this is optical shading, not real backdrop blur. The original film supports keeping the navigation distinct from dense content.

Added `Modifier.lessonReflectiveEdge(interactionSource,reducedMotion,cornerRadiusDp,enabled)` and integrated it into ElasticSurface. Press now raises local reflected light with the same finite interaction system while reduced motion keeps only a static material edge. The gradient, stroke and geometry are built inside drawWithCache and remain cached across animation ticks; alpha is read inside onDrawWithContent. Stroke is inset half its width so rounded edge clipping does not create uneven bright pixels. Radius is clamped to actual bounds for compact/circular controls. Disabled controls can suppress the effect completely. API26-safe only; no RenderEffect, offscreen buffer, runtime shader, or pointer handler added.

Sent concrete finding to root and Motion: the current dock lens Canvas allocates a new linear gradient/list and Stroke every animated frame. Its remembered Path and cached outer dockEdge are already correct. Suggested normalized/cached brush transformed with lens bounds and prebuilt density-dependent strokes. Agent05 does not edit the dock, which Motion owns.

Backdrop blur currently applies to content only while the main menu is open and reduced motion is off. Compose blur is ignored below API31; the modal scrim/opaque menu provides the baseline fallback. Runtime frame-time and reduced-motion switch behavior remain device verification gates, not source-review claims.

# Agent 04 — Motion Design Engineer

## Pass 1: research and implemented icon system

Actual invocation: `/root/motion`, 2026-11-28.

Task: inspect build stack, research official spring APIs, implement animated navigation glyphs and document physical motion integration.

Changed files: `app/src/main/java/app/lesson/ui/Motion.kt`, `docs/MOTION.md`, this ledger.

Checks: inspected project Gradle configuration; official Android animation customization and quick guide sources via web search; source inspection for finite-only animations and draw-phase state reads. No Gradle compile or emulator test run by this agent in this pass.

Problems addressed: generic static icon set, possibility of infinite idle animation, content description duplication, animation geometry tied to fixed physical pixels, inconsistent animation presets.

Remaining: parent integration and compile, 48dp target owned by parent, screenshots, motion recording, reduced-motion behavior verification. Passes 2 and 3 remain pending and must not be counted yet.

## Pass 2: dock physics after explicit user redesign

Actual invocation: `/root/motion_refinement`, 2026-11-28. This is a real second role pass; the first motion agent's environment session was unavailable.

Task: replace a generic four-slot bar with a physically separate left circular menu and right three-tab dock, retaining school business logic untouched. Re-read DESIGN_AUDIT.md and previously researched motion sources instead of repeating research. Inspected reference contact sheet and extracted/inspected 16 temporal frames at 8fps from 12–14s (`docs/reference/transition-12-14.png`): tab selection is compact, profile transition is localized and settles, background has no required app-wide glass treatment. These are frame observations, not a measured inertia claim for the reference.

Changed files: `ui/LessonDock.kt`, `docs/reference/transition-12-14.png`, this report, `docs/MOTION.md`. `Motion.kt` individually animated vector clock/calendar/chart geometry is reused; the menu has its own stroke deformation.

Implemented: custom normalized-coordinate Animatable lens; spring retargeting .72/430; bounded drag rubber resistance; release projection using measured pointer velocity and initial spring velocity; stretch/compression derived from spring speed + pressure; cached outer specular rim; native tab semantics, 48dp+ touch bounds, RTL tab mapping, physical menu-left order, reduced-motion no drag translation/deformation. No permanent animation loop. Glass treatment is honestly opaque optical shading with contrast-safe fallback; there is no false backdrop-blur claim.

Checks performed: source/API review against existing resolved Compose1.7 project conventions; source scan for finite-only animation; inspected actual temporal video frames. Central Gradle compilation, drag/tap/cancel recording, frame timing and final rendered polish remain root's next checks. Do not count pass3 or visual approval yet.

# Performance and battery evidence

## Pass 1 — 2026-11-28

Agent10 reviewed the actual Compose, PDF, AI retrieval and background-worker sources. The only application file changed in this pass is `ui/ProgressScreen.kt`.

### Implemented improvement

Previously every composed subject row filtered the complete grade journal and recomputed its weighted mean; grade rows linearly searched subjects and recreated locale formatters. With `S` subject summaries and `G` grades, repeated summary construction could require `O(S × G)` grade visits on recomposition.

The screen now remembers one `subjectId -> grades` grouping, its subject means, overall mean, `id -> subject` lookup, selected journal and locale formatter. Summary construction is `O(G + S)` when source data changes. Scroll and unrelated state recompositions reuse these objects. Grade-row date labels are remembered by epoch day and formatter. No feature, ABI, language, scale or visual identity was removed.

Weights are divided by the largest positive group weight before the ratio is calculated. This preserves valid very small weights that the previous `value/max × weight` expression could underflow. Empty collections still produce `null`/an em dash rather than fabricated zero performance.

### Actual observations, not a benchmark

Read-only `adb shell dumpsys meminfo app.lesson` and `dumpsys gfxinfo app.lesson` were collected from the isolated `emulator-5580`, Android API35, x86_64, development/debug version0.1.0-dev. Root was running UI tests during this period; the app PID changed between observations. No app state, counters or UI was altered by Agent10.

- First read: PID4191, total PSS111357KB;21 rendered frames,19 deadline-janky frames, median28ms.
- Saved later read: PID4762, total PSS193583KB;45 rendered frames,44 deadline-janky frames, median150ms. Raw output is in `performance/pass1-meminfo.txt` and `performance/pass1-gfxinfo.txt`.
- This sample includes debug startup/test/overlay work and software-emulator graphics. It cannot establish a steady-state animation, battery, cold-start, physical-device or release performance result. The observed jank is not hidden and no claim of smoothness is made.
- The on-disk universal debug APK was approximately71MiB at observation time. It retains all four native inference ABIs. This is not a verified final release size.

### Source audit and remaining work

1. PDF rendering is on IO; zoom/pan use a graphics layer. Dimensions are capped at1440 by4096 with preserved aspect. ARGB8888 has at most~22.5MiB pixels per rendered bitmap, and replacement can temporarily retain an old page as well. Use actual long/large PDFs to inspect peak memory and repeated-page behaviour; no PDF memory result is claimed here.
2. AI lexical retrieval is bounded to128 projected notes ×12000 characters, at most3 selected snippets and1800 context characters, on the inference worker. Native model memory and thermal load remain unmeasured with a real model.
3. Existing icon/effect springs are finite and read motion in drawing/layer phases; no idle ambient loops were found. The new custom dock was still being implemented by Agent04 and requires a second pass.
4. Reminder and widget workers materialise `allHomework()` only to count due rows; widget also loads all lessons to find one. Add SQL count/next queries before large-data qualification. For school-scale small records these are functional; there is no evidence of a measured battery regression.
5. The Planner clock uses a30s composition coroutine; it is not explicitly stopped at lifecycle `STOPPED`. Move this to a lifecycle-started scope before final battery qualification.
6. `DraftSaver.kt` correctly keeps large note bodies out of Bundle, but its saver performs synchronous AtomicFile I/O/fsync on the main thread during state save. Large-note/disk-full lifecycle tests and an asynchronously prepared draft design remain important.
7. No cold-start timing, Macrobenchmark, BaselineProfile, R8/release smoothness, sustained inference, physical low-memory device, or battery-duration test has been executed by Agent10. Final performance pass remains open.

No Gradle build or suite was launched by Agent10; root owns central verification. `git diff --check` for the changed screen returned no whitespace errors. The subsequent central build must compile the latest source and verify the numerical/result behaviour.

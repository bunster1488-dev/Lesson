# Lesson — remaining work and evidence

## Active visual correction requested by user
- [x] Save original critique in DESIGN_AUDIT.md; preserve existing business logic.
- [ ] Reinspect video movement, not only still frames, before polish.
- [ ] Monochrome AMOLED default and compact premium composition; remove green dominance and oversized empty hero.
- [ ] Separate circular menu LEFT + floating THREE-tab pill RIGHT; library/settings in menu.
- [ ] Individual vector icons; spring indicator with finger tracking, deformation, inertia, interruption.
- [ ] Selective local glass with API fallback and accessibility contrast.
- [ ] Actual screenshots and interaction recording after implementation; independent critic review and fixes.
- [ ] All required specialist passes, including final polish; actual evidence in AGENT_LEDGER.md.

## Functional and safety work
- [x] Native Compose app, real Room CRUD, RU/RO/EN, preferences, local files and notes.
- [x] Validated JSON backups, transaction rollback, initial 24 unit/integration tests pass.
- [x] Subject cascade deletion + undo, backup preview, pre-restore snapshot + undo implemented; latest changes need tests.
- [x] Local inference SDK and bounded cited note retrieval implemented; compatible model inference unverified.
- [x] WorkManager reminders and real widget implemented; device verification pending.
- [ ] Fix official wrapper script/JAR mismatch before latest central rebuild.
- [ ] PDF reader ARGB8888 correction and actual PDF import/read test.
- [ ] Move backup count preview parse fully off main thread; recovery regression tests.
- [ ] Compose tests on emulator; latest JVM tests/lint; signed release gates and R8 verification.
- [ ] Full requirement matrix reconciliation. Missing requested features remain explicit; no release-ready claim.
- [ ] OCR/table/multimodal inference, math tools, external AI providers.
- [ ] Multiweek timetable/calendar exceptions, full grading policies, study preparation.
- [ ] Live Updates/DND/AOD/lockscreen/OEM & Band compatibility qualification.
- [ ] Signed update manager and verified safe upgrade/downgrade path; owner key/licence/publication required before public release.

## Lesson 7 recovery, 2026-11-29

- [x] Recover SDK/JDK/Gradle and install a target SDK 36 baseline. The Android 15 baseline passed all 10 instrumented tests, including native two-page PDF rendering and dock drag/reduced-motion/200% Romanian targets.
- [x] Resolve the baseline R8 failure caused by optional MediaPipe annotations. Keep the native async callback and generated protobuf fields in the latest release build.
- [x] Implement calculator input, decimal arithmetic, percentages, history and clipboard copy.
- [x] Route PDF reading full-screen and export plain-text notes via Android's document picker and share sheet.
- [x] Preview and validate backup data together off the UI thread and update Today across day changes.
- [ ] Exercise export in multiple SAF providers, qualify actual MediaPipe inference, run API 36 runtime QA, and finish the rest of the Android 7.0 acceptance matrix.
- [ ] Begin Lesson Wear after the Android acceptance gate.

## Коррекция плотности меню после 8.67

- [x] Восстановить плотность панели до 8.66 и убрать плотную подложку справа, сохранив широкий градиент размытия.
- [ ] Подтвердить вид и плавность на физическом телефоне и проверить путь Android 12.

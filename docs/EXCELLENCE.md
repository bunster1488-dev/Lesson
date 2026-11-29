# Independent excellence supervision

## Pass 1 — 2026-11-28

Agent15 `/root/excellence` reviewed the current Kotlin sources, README, agent evidence, actual first-build screenshot `screenshots/01-today-empty.png`, and actual JVM XML reports. No Gradle command, UI gesture, native model inference or device benchmark was run by this agent. Source changed during review; findings are tied to the observed code and require reconciliation after fixes.

**Public release blocked.** This is meaningful native implementation, but it does not yet satisfy the requested complete school operating system. No paid tier, fake school records or synthetic AI response implementation was found in the inspected source. Existing honest development-status wording must remain until the matrix and device gates are complete.

### Actionable defects

| ID | Priority | Evidence and user consequence | Required correction / verification |
|---|---|---|---|
| E15-01 | P1 functional blocker | `DocumentReader.kt` created `Bitmap.Config.RGB_565` and passed it to `PdfRenderer.Page.render`. Android's renderer requires an ARGB destination, so valid PDF pages reach the generic failure state. | Use ARGB_8888 with the existing pixel cap. Import and render a genuine multi-page PDF in the app, change pages, rotate, leave during render, and verify no file/bitmap leak or crash. Primary contract: [Android PdfRenderer.Page.render](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer.Page). Source defect; no failed device test claimed. |
| E15-02 | P1 performance/robustness | `LessonApp.kt` prevalidates imported JSON on IO, then `remember(json){LessonRepository.parseBackup(json)}` parses the complete allowed 10MiB again during dialog composition on Main. This can stall a weak device precisely while presenting a recovery operation. | Carry the already validated immutable count summary/parsed data from IO; never reparse the file on Main. Exercise a near-limit backup and measure responsiveness. |
| E15-03 | P1 data/lifecycle risk | Editor writes run in `rememberCoroutineScope`. Rotation can cancel observation after Room commits while a new-record draft remains restored and `saving` resets. A repeated Save may create another row. | Own the operation and stable record identity in a ViewModel/repository, survive recreation, and report its completed outcome once. Add a test that recreates around a delayed save/commit and verifies one record. Current source risk, not a reproduced race. |
| E15-04 | P1 lifecycle/data risk | The open form saves a full Serializable `NoteEntity` and separately saves edited note text of up to200,000 characters into instance state. Long original and edited text coexist, along with parent/holder state. This creates a saved-state Binder-size risk and can crash recreation. | Store IDs/small navigation state in the Bundle; put large drafts in a private durable draft store or database. Test maximum-length non-Latin notes across recreation/process death. Do not solve by silently truncating user input. |
| E15-05 | P1 error handling | `LessonViewModel.preferences()` launches `prefs.save(p)` without handling IO failure; disk-full/write failure can escape a Main coroutine and terminate the app. | Surface a localised retryable setting-save error and keep the actual saved preference authoritative. Test a failing preference writer. |
| E15-06 | P2 deletion recovery | Subject/row undo payload and snackbar live only in composition-local coroutine state. Rotation immediately after deletion removes the only Undo route even though the linked rows are already deleted. | Retain the undo action in a ViewModel or transactional trash store with a clear expiry. Verify delete→rotate→undo restores subject and all children. Existing cascade+undo for uninterrupted use is real and acknowledged. |

### Evidence sufficiency

The reports currently inspected prove **24 JVM/Robolectric tests, zero failures/errors**: Input1, RoomIntegrity7, BackupSecurity12, LessonMath4. They cover an earlier integrated source state. They do not prove the subsequently added native PDF reader, RAG integration, recovery-file workflow or nested-editor lifecycle. Three Compose instrumentation tests exist but this agent has not seen their executed result. Six additional lexical retrieval tests are reported by the AI specialist with an isolated Kotlin/JUnit command; central app verification still matters.

The actual screenshot shows the first-build FAB covering an Assignments Add action and unnecessary empty sections. The latest source removes the FAB, simplifies no-subject Today and separates Planner date from Today. These are acknowledged fixes requiring a new render, **not reopened source bugs**. Source also now includes real subject deletion with linked-row restoration, strict validated backup preview, atomic SQL completion toggles, and a pre-restore snapshot. Their existence is not equivalent to all lifecycle/error paths being tested.

Remaining qualification gates include: current full build/lint/UI tests, real ru/ro/en light/AMOLED and large-font screenshots, motion recordings with interruption/reduced motion, native inference with a compatible licensed model, minimum/weak-device behavior, actual background reminder/widget behavior and battery tests. `REQUIREMENTS_MATRIX.md` should separately retain all missing feature requirements; this report does not reclassify absent OCR, grading policies, system integrations or update/rollback as completed.

### Scope and agent-process integrity

There is one Lesson application and no observed paid gates or Lite APK. Infrastructure is local/free in the inspected design. The top-level agent ledger is stale relative to specialist reports and must be reconciled with actual dispatched work before delivery. Missing required passes must be stated; copying a first-pass note into a second-pass section is not participation. Public signing, licence choice and publication remain explicit release decisions, not automatic side effects of a debug build.

Final supervisor pass is pending real current-state evidence and reconciliation of E15-01–06.

# Independent QA — Agent09

## Pass 1: source inspection and executable coverage (2026-11-28)

No tests have been executed by this specialist: root owns all Gradle/device execution to avoid concurrent output corruption. Added tests are pending compilation and execution until root reports actual results.

### Meaningful test boundaries

`RoomIntegrityTest` uses real Room + SQLite on Robolectric API28, with no mocked DAO. It covers:

1. Editing a subject preserves linked lessons/homework/grades (`@Upsert`, not delete+insert).
2. Subject deletion cascades only its owned school records and retains independent notes/books and unrelated subjects.
3. SQLite rejects orphan homework.
4. A malformed/future backup leaves all six live tables unchanged.
5. A deliberate SQLite trigger aborts note insertion halfway through restore: the entire replacement must roll back, including the initial deletes. This exercises the actual transaction failure path, beyond parse validation.
6. All six tables and assignment completion state survive export/restore.
7. Closing/reopening a disk database preserves completion and deletion state.

`EditorAndHomeworkTest` runs Compose instrumentation against an isolated in-memory Room database. It covers required subject validation, Unicode draft state restoration and save; assignment editor persistence; completing then reopening completed assignments through the Done filter and uncompleting without deleting the task. These tests do not clear or seed the production `lesson.db`.

### Findings sent to orchestrator

- Subject deletion exists in DAO but is not exposed in current UI. Spec's complete CRUD requirement remains open for subjects.
- Backup import confirmation is shown before validation and has no item-count preview. Failures are generic; malformed files should be rejected before destructive confirmation, and supported contents should be summarised.
- Assignment toggle uses a captured completion state. Two rapid taps before Flow updates both issue the same value, so double-toggle can collapse into a single toggle. An atomic `completed = NOT completed` DAO operation or per-row pending guard is preferable.
- Root/architect already track transient `busy` state rotation and Java `InputStream.readNBytes` compatibility on older Android; QA does not claim to have independently device-tested their corrections.
- Undo snackbar lifetime is composition-owned; rotation during undo loses recovery action. A retained pending-deletion record or delayed delete is needed for stronger accidental-deletion guarantees.
- No actual AI model inference, OEM notification behaviour, TalkBack session, weak-device frame trace or update rollback is verified by this pass.

## Required pass 2

Review root's actual test reports, investigate failures, rerun only justified checks through root, and inspect regression status after fixes. Do not call source review final release certification.

## Pass 2: native rendering and custom dock regressions (2026-11-28)

This is an independent second specialist pass after the visual correction in `DESIGN_AUDIT.md`. Source review and test authoring are distinguished from device execution. No Gradle/device mutation was run by this agent; Agent00 still centralises execution.

### Existing evidence actually inspected

The persisted XML reports contained **30 JVM/Robolectric tests, zero failures/errors**, and **3 connected Android UI tests, zero failures/errors** at inspection. These reports belong to the earlier source state; they do not certify the subsequent SDK36, dock, PDF, recovery and editor refinements.

### New device tests

`DocumentAndDockTest.kt` adds four tests:

1. A real two-page PDF is generated with Android `PdfDocument`, written to a test-owned `MediaStore.Downloads` content URI and opened by the production `DocumentReader`. The test waits for rendering, checks the actual image's center color, advances to page2 and checks its different rendered color, verifies page-boundary controls and the reader's Back callback. It catches the previous RGB565 renderer failure, and avoids accepting a mere page-number change as proof that a new bitmap rendered. It requires API29+ for test-owned Downloads insertion; the production reader retains API26 compatibility.
2. The custom dock must expose a physically separate left menu and three nonoverlapping tab targets. A real pointer drag from Today to Progress must select Progress **exactly once**, checking that a child click did not also fire. Menu activation must not silently switch a tab.
3. Reduced motion must retain accessible native tab clicks; a swipe must not become a drag selection when continuous tracking is disabled.
4. Romanian at200% text must retain four separate controls with minimum48dp targets.

The PDF and dock fixtures are created only by instrumentation; no school data is seeded into the production application. The PDF URI is deleted after the test. Tests are pending central compile/device execution; authored assertions are not passing-result claims.

### Reconciliation of first-pass findings

- Subject deletion is now exposed with confirmation, cascaded rows captured for undo, and the undo action retained in `LessonViewModel` across rotation. Persistent process-death trash is still absent.
- Backup input is now bounded and validated on IO before confirmation; the preview uses the already parsed `BackupData`. Recovery snapshots and restore-undo are implemented; latest filesystem regression cases await central execution.
- Homework completion now uses SQL `completed = NOT completed`, removing the stale-observed-state double-tap race in production.
- The copied wrapper script/JAR mismatch was corrected; subsequent environment cache corruption is a build-infrastructure issue, not evidence of an app pass/failure. Source now targets SDK36; the new isolated build must finish before certification.
- The PDF bitmap is now ARGB8888. Source correction is necessary; the new actual-render test is the verification gate.
- The dock is custom vector/spring/drag code, rather than a standard navigation-bar animation. Tests verify behavior and bounds; recorded motion and independent visual critique remain necessary to judge quality.
- AI inference with a compatible licensed model, OCR/table/multimodal features, real OEM/Band behavior, battery/frame qualification, full accessibility/TalkBack and signed update/downgrade remain unverified or incomplete. This pass does not approve public release.

# Security and data integrity

## Scope and actual review
Agent 11 reviewed `Entities.kt`, `LessonDatabase.kt`, `LessonRepository.kt`, `AiViewModel.kt`, `LocalAiProvider.kt`, the source Android manifest, and backup/file intents in `LessonApp.kt` on 2026-11-28. This is a source audit, not a penetration test or final release certification. Gradle execution is centralized in the orchestrator.

## Positive controls present
- No account, advertisements, analytics SDK, or INTERNET permission in the debug merged manifest inspected during pass 2. WorkManager adds WAKE_LOCK, ACCESS_NETWORK_STATE, RECEIVE_BOOT_COMPLETED, and FOREGROUND_SERVICE; the source requests optional POST_NOTIFICATIONS. Recheck the release merged manifest because dependency/build variants can change it.
- Room uses private application storage, foreign keys, indexed references, and an explicit schema version. No destructive-migration fallback. Version-1 migration/rollback behavior for a future schema has not been exercised.
- Backup data is completely parsed, entity-validated, reference-checked, and deduplicated before one replacement transaction. The existing 7-test `RoomIntegrityTest` result XML reports 0 failures/errors, including injected insert failure rollback. This is Robolectric/SQLite coverage, not a hardware power-loss test.
- Backup export reads all tables in a single transaction. Import accepts format `lesson-backup`, schema version 1, at most 10 MiB and 20,000 rows per table. Export now enforces the same size/count bounds before returning data so that it never reports success for an unimportable oversized file. Large-data backup beyond these bounds needs a future streaming format.
- File access uses the system document picker and persisted read grants rather than blanket storage permissions. Backup only includes document URI metadata, not document bytes. A restored reference does not gain a read permission; opening can fail and the UI reports an error.
- Imported model bytes use app-private `noBackupFilesDir`, bounded streaming, free-space checks, SHA256 calculation, fd sync, and atomic replacement. Previous model survives pre-replacement failure. File hash is an integrity identifier, not proof of model authenticity.

## Findings fixed in first pass
1. `JSONObject.getLong/getInt` silently coerce strings and truncate fractional numbers. A malformed backup could change IDs or references. The parser now requires numeric primitives, exact integer conversion, positive IDs within interoperable JSON integer range, and strict string/boolean types.
2. A deeply nested unknown JSON value could overflow a recursive JSON parser before validation. A bounded iterative nesting scan now runs before `JSONObject` creation (maximum depth 16), with correct handling of quoted and escaped text. Size is checked first.
3. Export previously could produce files exceeding its own restore count/size limits. Export now fails before opening the output stream rather than reporting a false successful backup.

`BackupSecurityTest.kt` covers valid Unicode and escaped brackets, empty backups, numeric-string/fractional/overflow/duplicate IDs, coercion, broken references, string booleans, extreme nesting, unsupported version and oversized input. The existing orchestrator result XML for these 12 tests reports 0 failures/errors. New recovery tests added in pass 2 are separate and were not executed by this specialist.

## Remaining risks and release gates
- Backup files are plaintext by design and the UI explains this. No encrypted portable backup/password UX yet. OS filesystem encryption protects private app data subject to device configuration; no custom at-rest database encryption is claimed.
- Model imports accept compatible-looking filenames/size and native runtime determines format validity. A file extension/hash is not a model safety check. Bundle/model provenance and compatible model/version validation need stronger user-visible documentation and real-device testing.
- Source UI now validates backups before displaying record-count preview and destructive confirmation. A private pre-restore snapshot supports undoing a confirmed restore. Recovery snapshot writes must finish, fsync, and verify byte-for-byte before any live rows are deleted; snapshot I/O failure aborts replacement. This is one previous state, not a versioned history or device-loss backup.
- Release signing configuration now requires an explicit owner-controlled key and has no debug-signing fallback. Automatic APK update signature verification, a signed update manifest, encrypted API-key storage, and a tested APK downgrade path remain absent. Data-restore undo is implemented; do not call binary updates/rollback ready.
- Model metadata preference commit failure may leave an installed model with stale display metadata; model bytes remain atomic. Model authenticity, performance, and malformed native input resilience remain untested.
- No production key has been created or published. No license is selected by this audit.

## Second pass — recovery hardening and final source audit

Reviewed the current restore snapshot implementation, backup preview UI, stable editor IDs/transient entity re-resolution, note draft Saver, WorkManager permissions, reminder redaction, signing gate and existing test result XML.

Changes:
- Extracted transaction-local snapshot encoding to avoid switching dispatchers/nesting export transactions while a restore transaction is held.
- Added explicit fd sync and bounded byte-for-byte readback after AtomicFile commit. Android AtomicFile may log rename/sync failures without throwing; a return alone must not permit deletion of live rows.
- Recovery reads now use AtomicFile.openRead so an interrupted legacy `.bak` write can be recovered; they bound actual bytes read instead of trusting a preliminary length check.
- Added 8 `BackupRecoveryTest` cases against real Room and real filesystem paths: all-table restore/undo/re-undo, blocked recovery directory, blocked snapshot write, malformed/missing/oversized recovery input, legacy interrupted AtomicFile recovery, and injected database-insert rollback with a saved snapshot.

Existing test evidence inspected: `BackupSecurityTest` 12/12 and `RoomIntegrityTest` 7/7 report 0 errors/failures in their result XML. Those results predate this new recovery-test addition. Root centralizes execution and must report the new results; no successful recovery-test run is claimed by this specialist.

Draft audit: the initial long-note Saver avoids Bundle overflow and constrains filename/path/restore size, but synchronously writes/fsyncs during saved-state callbacks and rethrows IO errors. This risks an ANR or lifecycle crash on slow/full storage. Reported to root for UI-owned mitigation. Stable 53-bit editor IDs fit parser bounds and re-save idempotently. Book creation must follow the same policy rather than auto-increment beyond an imported maximum ID; reported to root.

Reminder notifications use private visibility plus a generic public version; widget contents are intentionally visible to the user's launcher. PendingIntents are immutable. No broad storage or model download permission is present.

## Final audit status
Two substantive specialist passes completed. Recovery/restore logic has stronger controls and executable regression cases; latest test execution remains centralized. Public release approval remains withheld for the broader release gates and unverified real-device/model/update behavior described above.

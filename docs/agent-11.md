# Agent 11 — Security & Data Integrity Engineer

Actual specialist thread: `/root/security`.

## Pass 1 — source audit and parser hardening (2026-11-28)
Task: independently inspect the actual offline storage/import/export/AI permission surface, fix concrete data issues, and record honest evidence.

Files changed:
- `app/src/main/java/app/lesson/data/LessonRepository.kt`
- `app/src/test/java/app/lesson/data/BackupSecurityTest.kt`
- `docs/SECURITY.md`
- `docs/agent-11.md`

Files reviewed: entities, Room DAO/database, repository, source manifest, backup/file UI intents, AI model importer and inference provider.

Problems found and fixed: fractional/string numeric ID coercion; text/boolean coercion; extreme JSON nesting before recursive parsing; export accepting size/count above its own restore limits. Concrete changes use exact numeric conversion, primitive checks, a bounded preparse scanner and export bound validation.

Checks actually performed: source reads and static diff inspection. Wrote 12 regression tests; did not run Gradle because the orchestrator owns builds. No device safety, transaction rollback or test-pass result is invented.

Remaining problems: plaintext backup only, no auto recovery snapshot, no validated restore preview counts, no signed update/rollback system, no future schema migration test, no real model security/device test; details in SECURITY.md.

## Pass 2 — recovery, state restoration and final source audit (2026-11-28)

Task from orchestrator: audit/fix the new automatic pre-restore snapshot and undo, add real Room recovery regression tests, inspect stable IDs and draft persistence.

Files changed:
- `app/src/main/java/app/lesson/data/LessonRepository.kt`
- `app/src/test/java/app/lesson/data/BackupRecoveryTest.kt`
- `docs/SECURITY.md`
- `docs/agent-11.md`

Problems fixed: AtomicFile's logged commit failures could permit replacement without a proven recovery copy; added explicit sync and byte readback before DB deletion. Recovery previously bypassed AtomicFile interrupted `.bak` repair and trusted length before read; now it uses bounded AtomicFile.openRead. Removed nested export dispatcher/transaction during snapshot creation by extracting transaction-local encoding.

Checks performed: actual source audit of latest repository, preview/confirmation UI, EditRequest stable IDs and process restoration, DraftSaver, source/merged debug manifests, WorkManager/reminder privacy, release signing configuration. Inspected existing XML results: BackupSecurityTest 12 tests and RoomIntegrityTest 7 tests have zero failures/errors. Added 8 recovery regression cases; did not run Gradle. Root must verify new code/tests centrally.

Problems reported to root: synchronous draft write/fsync and thrown IO errors risk lifecycle crash/ANR; BookEntity import still autogenerates IDs while other editors use bounded stable IDs. These are UI-owned changes outside this agent's permitted edit area.

Final polish result: two real specialist passes complete. Data source hardened and regression coverage added. Recovery test execution and real hardware fault testing remain unverified by this agent; security/public-release gates remain open as described in SECURITY.md.

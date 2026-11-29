# Lesson Android architecture

Status: implemented development architecture, not a public-release certification.

## Toolchain evidence and selected baseline

The first architecture pass inspected the actual local filesystem. Found Android SDK at `/mnt/data/android-build/sdk` with platform 35 and 36, build-tools 34.0.0/35.0.0/36.0.0; JDK17 at `/mnt/data/android-build/jdk-17.0.21+9`; cached Gradle 8.10.2, Android Gradle Plugin 8.7.3 and 8.10.1, and Kotlin Gradle plugin 2.0.21. System default Java was 25.0.1 and should not be used for this AGP baseline. The first pass evaluated Gradle 8.10.2, AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01, Room 2.7.1, KSP 2.0.21-1.0.28 and SDK 35. The recovered project uses Gradle 8.11.1 and compile/target SDK 36 with min SDK 26. Version selection follows installed evidence and is not a claim these are the newest versions. Root handles actual build validation.

## Implemented layers

- `MainActivity`: single Compose host, edge-to-edge window.
- `LessonApp` and feature screens: declarative rendering and short user operations.
- `LessonViewModel`: process-local screen data owner. Room and preferences flows use `stateIn(viewModelScope, WhileSubscribed(5000))`; UI subscribes with lifecycle-aware collection.
- `LessonDatabase`: application-context singleton Room database. Six real persisted tables: subjects, lessons, homework, grades, notes, books. Subjects have indexed FK dependents. No demonstration seeding and no destructive migration fallback.
- `LessonRepository`: bounded, versioned JSON export/import; parsing and referential validation precede a single replacement transaction. Export is a transaction too, so table snapshots are consistent.
- `PreferencesStore`: one application-context Preferences DataStore. Only noncritical appearance preferences reset after settings corruption; IOException during reads falls back to defaults. This does not alter school data.
- `ai`: separate inference provider and view model; AI failure must not prevent opening core school data.

## Data and compatibility rules

Dates are epoch days, times are local day minutes, weekdays are ISO 1..7. This avoids translating user schedule intent into UTC instants prematurely. A current class uses a half-open interval [start, end). Numeric grade records retain value, scale maximum and weight; analytics normalize before aggregation. Text grading and alternate-week schedules are not implemented and must remain in the gap matrix.

Room entities reject invalid ranges, nonfinite numbers, excessive strings and invalid identifiers. Backups additionally reject duplicate IDs and broken references. Imported book entries retain content URIs, not embedded document bytes or transferable Android URI permissions; opening on another device can fail and requires relinking.

Database version 1 schema must be committed from Room export after successful KSP generation. Every future schema version requires an explicit migration and migration test with representative prior data. Never introduce `fallbackToDestructiveMigration` for school data. Before downgrade, export a portable backup while the newer version can still read its database. APK rollback without a schema-compatibility plan is not safe.

## Lifecycle audit and remaining work

Observed good: application context retention, lifecycle-aware subscriptions, stable record IDs, transactional imports, bounded backup parsing, persistent selection via saveable state. Fixed preference read IO handling and settings-only corruption recovery in the second architecture pass.

Observed issue reported to orchestrator: backup/import busy state was saveable although its coroutine used composition scope; rotation could restore busy=true after cancellation. Reset transient busy state or move full operation and result into ViewModel. UI mutations still generally run in composition scopes; cancellation between deletion and Undo can remove the Undo opportunity. Open editor requests and their entities now implement Serializable and use saveable state, allowing existing saveable field drafts to restore with the open editor. This is Android saved-instance-state restoration, not a durable draft history. Operation event handling in ViewModel, explicit loading/error state for database observation, and multi-window/tablet navigation need further work.

A successful compilation does not establish migration safety, full offline behavior, TalkBack quality, or public-release readiness. These require their respective independent tests.

# Lesson repository

- Start with PROJECT_SPEC.md. In this workspace, use .ai-memory/REQUIREMENTS_MAP.md to open only the needed master sections.
- Read targeted files and Git diffs. Keep agent assignments scoped, batch compatible edits, and extract results from build logs.
- Use one Gradle build and at most one emulator at a time. Record verification against the exact artifact. Keep local host state and credentials out of version control.
- Check free space on the system, artifact and temporary volumes before long builds and after emulator runs. Reclaim disposable files from completed runs after verifying the retained release artifacts.
- Apply data-model upgrades with additive migrations and backup compatibility tests. Keep Android and Wear results distinct.
- Use FEATURE_MATRIX.md to track gaps. Complete Android acceptance before Wear synchronization and implementation.
- After each significant Lesson milestone and after every user message about Lesson, refresh the project handoff with new decisions, verified results and open work before returning the result. During longer work, update the current handoff at scope changes and verification milestones while the task is still running. Use AI Memory when connected; otherwise update local .ai-memory/HANDOFF.md and update .ai-memory/STATE.md only for durable changes. Keep one current summary, skip repeated details, and never record credentials or personal data.

## Persistent project rules (2026-12-04)

- Start at [PROJECT_SPEC.md](PROJECT_SPEC.md), [project index](docs/PROJECT_INDEX.md), and [.ai-memory/REQUIREMENTS_MAP.md](.ai-memory/REQUIREMENTS_MAP.md); consult [DECISIONS.md](DECISIONS.md), [.ai-memory/HANDOFF.md](.ai-memory/HANDOFF.md), and [AGENT_LEDGER.md](AGENT_LEDGER.md) for constraints, current state, and actual agent work.
- Preserve the existing app, AMOLED design, typography, three-tab dock, drawer, animations, settings, offline-first data, minSdk, RU/RO/EN, Room data and backup compatibility. Extend existing modules; use additive migrations only. Never replace real behavior with mocks or canned AI answers.
- Do not add mandatory registration, ads, paid backend/dependencies, or telemetry. Do not change the established app signing identity or publish a release without explicit user authorization.
- For each GitHub APK release, prepare the user-facing Markdown notes described in [docs/RELEASE.md](docs/RELEASE.md). Explain what changed, where to find each feature, and any installation or availability limits. Ship identical notes inside the APK.
- Before data, backup, secrets, provider, migration, signing, or release changes, follow the applicable security and compatibility checks in `docs/SECURITY.md`, `docs/RELEASE.md`, and `DECISIONS.md`.
- Resource routing: small docs/search/translations/tests → Luna Low/Medium; feature implementation → GPT-6.2 Sol Medium; architecture or complex logic → Sol High; critical Band 9 Pro connectivity → Sol Extra High. Use an agent only for a bounded independent task, pass only its needed context, and report only actual tool-selected models and completed reviews. For UI changes retain two specialist passes and three Product Design/Motion/Visual Effects passes; do not run multiple Gradle builds or emulators at once.
- Do not reopen completed work as new backlog items: Liquid Glass, adaptive dock, graphite blur, attachment menu, and Material 3 Expressive. Their source of truth is the existing implementation and feature matrix.

# Agent 07 — AI/ML Engineer

## Pass 1 — implementation, 2026-11-28

Actual spawned specialist: `/root/ai_ml`.

Task: research a zero-cost local inference runtime and implement real model import/inference UI, avoiding synthetic answers.

Changed files:
- `app/src/main/java/app/lesson/ai/LocalAiProvider.kt`
- `app/src/main/java/app/lesson/ai/AiViewModel.kt`
- `app/src/main/java/app/lesson/ai/AiScreen.kt`
- `docs/AI.md`
- `docs/agent-07.md`

Checks actually executed: official Google developer documentation search/open; HTTP 200 SDK POM download; 21.7 MiB SDK AAR download; archive ABI listing (arm64-v8a, armeabi-v7a, x86_64, x86); `javap` on exact SDK engine/session/options/backend classes; direct primary source inspection of asynchronous cancellation handling. No inference result or hardware performance claimed.

Problems found and addressed: stale MediaPipe guide now redirects to LiteRT-LM (recorded maintenance/migration decision); engine API itself has no cancel but session API does (implementation uses sessions); model operations can race (one worker plus busy guard); destructive partial model import (temporary file and atomic replacement); native work must not be closed while active (future settlement then close); prompt character length does not predict tokens (actual tokenizer bound added).

Remaining: root integration dependency/build verification, real model and device inference test, OCR/RAG/multimodal/math and external providers. Second optimization/audit pass pending; this is not a final-polish claim.

Compile attempt: ran `JAVA_HOME=/mnt/data/android-build/jdk-17.0.21+9 ./gradlew :app:compileDebugKotlin` once; it completed with errors in unfinished shared UI/repository integration, no errors reported in the AI source files. The first concurrent root build suffered a resource-output collision; root has centralized all subsequent builds. Full compilation remains unverified until root reruns after integration fixes. AI SDK manifest minSdk 23 and all four native ABIs were inspected; it declares no network permission.

## Pass 2 — retrieval, optimization and audit, 2026-11-28

Actual follow-up specialist turn: `/root/ai_ml`, requested by Orchestrator. This is a real second task, not a copied first-pass entry.

Task: implement bounded optional note retrieval, test it, audit native cancellation and 32-bit model memory limits.

Changed files: `ai/NotesRetriever.kt`, `ai/LocalAiProvider.kt`, `ai/AiViewModel.kt`, `ai/AiScreen.kt`, `app/src/test/java/app/lesson/ai/NotesRetrieverTest.kt`, `docs/AI.md`, this ledger.

Implemented: real bounded Room projection on AI worker, Unicode lexical ranking, source-labelled snippets, explicit user opt-in, 1,800-character rendered-context bound, actual-tokenizer <=768-token total input enforcement, visible used-source excerpts. Native cancel moved off main; cancel/cleanup lock retains thread-safe session ownership. Stop output is visibly marked incomplete. Model import and inference reject >512 MiB files on 32-bit runtimes.

Checks actually executed: six isolated pure Kotlin/JUnit tests, compiled using cached Kotlin 2.0.21 compiler into `/tmp/lesson-ai-retrieval-tests` and run with JUnitCore. Result: `OK (6 tests)`, 0.388 seconds. No Gradle invocation in pass 2; root owns integrated app build and emulator tests.

Problems found/fixed: synchronous native cancel could block UI; imported models up to 4 GiB cannot be safely addressed by 32-bit processes; uncited full-note injection lacked bounded retrieval; stopped partial answer could look complete; ranking candidate accidentally retained unnecessary match objects (removed).

Remaining: no real model output or cancellation latency evidence, native fault/thermal/device qualification, PDF/semantic RAG, OCR/table parsing, multimodal prompts, math tools and online providers. This pass improves concrete implementation and tests but does not claim those master-spec requirements are complete.

Additional cancellation audit: cancellation now captures the current provider and a per-operation token. A delayed cancellation task for a prior request cannot cancel a subsequent import/generation. This was found by reviewing cross-thread completion/start ordering; the native path itself still awaits device testing.

# Lesson project index

Compact routing map for follow-up work. Start with [AGENTS.md](../AGENTS.md), [PROJECT_SPEC.md](../PROJECT_SPEC.md), [.ai-memory/REQUIREMENTS_MAP.md](../.ai-memory/REQUIREMENTS_MAP.md), and [FEATURE_MATRIX.md](../FEATURE_MATRIX.md). Current work and next step: [.ai-memory/HANDOFF.md](../.ai-memory/HANDOFF.md).

## Architecture and integration points

| Area | Entry points | Purpose / integration boundary |
|---|---|---|
| Android host and navigation | `app/src/main/java/app/lesson/MainActivity.kt`, `ui/LessonApp.kt` | Single edge-to-edge Compose host; three main tabs, drawer, lesson mode, settings, chats, feature routing. |
| UI system | `ui/Theme.kt`, `LessonTypography.kt`, `LessonDock.kt`, `LessonDockBackdrop.kt`, `ProgressiveDrawerBlur.kt`, `Motion.kt`, `GraphiteMotion.kt` | Shared theme, typography, dock, drawer backdrop and transitions. Reuse these; don't recreate completed effects. |
| School data | `data/Entities.kt`, `LessonDatabase.kt`, `LessonRepository.kt`, `LessonTimetable.kt` | Room, core records, timetable resolution, transactional repository and portable backup. Schema version 12; migrations are additive. |
| Preferences and profile | `ui/Preferences.kt`, `SettingsScreen.kt`, `OnboardingScreen.kt`, `GradeScalePicker.kt` | DataStore-backed profile, appearance, onboarding and grade-scale selection. |
| AI and chat | `ai/AiViewModel.kt`, `AiScreen.kt`, `LessonChatScreen.kt`, `LessonChatStore.kt`, `RemoteAiProvider.kt`, `LocalAiProvider.kt` | Provider selection, inference, persistent chat and model configuration. Keep API use opt-in and real. |
| Lesson AI context | `ai/LessonStudySession.kt`, `LessonStudyAssistantScreen.kt`, `LessonQuickStudy.kt`, `NotesRetriever.kt`, `library/LocalDocumentText.kt` | Active lesson, user-approved study context and indexed textbook retrieval. |
| Diary/OCR | `diary/DiaryScanScreen.kt`, `DiaryOcr.kt`, `RemoteDiaryOcr.kt`, `CloudVisionOcr.kt`, `DiaryImportPlan.kt` | Local/cloud recognition and review-before-commit import path. |
| Homework and schedule changes | `data/ScheduleChangeParser.kt`, `ScheduleChangeResolver.kt`, `ui/ScheduleChangesScreen.kt`, `ui/Editors.kt`, `ui/HomeworkCompletion.kt` | Replacement lessons, class filtering, recurring lessons, assignment editing and completion. Planner smart lists: `ui/AssignmentLists.kt`, `ui/AssignmentQuickAction.kt`, `ui/PlannerScreen.kt`. |
| Planner and study material | `ui/PlannerScreen.kt`, `LibraryScreen.kt`, `DocumentReader.kt`, `BookStudyMarker.kt`, `lesscards/LessCardsScreen.kt` | Calendar, books, page references, notes and spaced repetition. |
| Math and grades | `data/Calculator.kt`, `ui/CalculatorScreen.kt`, `GradeForecast.kt`, `GradeScalePicker.kt` | Arithmetic, grade calculations and configurable 5/10-point maximum for new entries. |
| System surfaces | `system/LessonWidget.kt`, `LessonLiveUpdate.kt`, `LessonBackgroundSchedule.kt`, `LessonSilence.kt`, `WearScheduleSync.kt` | Home-screen widgets, notifications/live updates, background schedule and phone-side Wear integration. |
| Xiaomi Band 9 Pro CN | `wear/lesson-band9pro/src/pages/index/index.ux`, `src/pages/timetable/index.ux`, `src/common/schedule.js`, `test/` | Separate Vela Quick App package/RPK. Its current dirty work is an offline read-only diagnostic variant; it is not Android UI and does not prove Mi Fitness sync. |
| Verification | `app/src/test`, `app/src/androidTest`, `wear/lesson-band9pro/test`, `docs/QA.md`, `docs/SECURITY.md`, `docs/RELEASE.md` | JVM, device, Wear, security and release evidence. Report each kind distinctly. |
| LessCalc solver | `math/MathEngine.kt`, `ui/MathSolverDestination.kt`, `ai/MathImageMedia.kt`, `ai/MathStudyExports.kt` | Offline exact AST solver, native notation and graphs, editable OCR/Vision and confirmed study exports. [Supported forms and limits](LESSCALC_SOLVER.md). |
| Lesson Visual Engine | `visual/`, `ai/AiPromptRegistry.kt`, `ai/LessonChatScreen.kt` | Validated scene blocks, native geometry and graphs, offline visual library and embedded Study Pack, Smart Today and LessCalc surfaces. [VisualSpec v1](LESSON_VISUAL_ENGINE.md). |

## Current audit status (2026-12-05)

These areas are present in Android source; statuses distinguish code/tests from live provider and physical-device evidence. Detailed acceptance rows are in [REQUIREMENTS_MAP.md](../.ai-memory/REQUIREMENTS_MAP.md) and [FEATURE_MATRIX.md](../FEATURE_MATRIX.md).

| Area | Verified in this checkout | Still open |
|---|---|---|
| Android reminders and smart lists | Room-backed homework lists, filters, sorting, deadlines and backup; JVM tests. Reminders are Android-local. | No Apple Reminders service integration; cross-restart end-to-end UI not confirmed in this audit. |
| AI Context | User-selected sources resolve against local records; bounded lexical notes retrieval, source IDs and citation checks; JVM tests. | No embedding/vector RAG or live-provider grounding evaluation. |
| Prompt Registry | Feature prompts are wired for generation, quiz and explanation paths. | `SUMMARIZE_SOURCE`, `GENERATE_FLASHCARDS` and `WEAR_CHAT` have no production call sites. |
| Study Pack | AI generation and actual mistake inputs, persisted pack/practice state, LessCards export; JVM/UI tests. | Live model output and every input route not exercised; generated schema validation is minimum-level. |
| Smart Today | Optional real AI plan request; validated catalog/actions; distinctly labeled deterministic fallback; JVM/UI tests. | No live-provider response-quality test. |
| LessCalc | Local exact solver, typed steps/conditions, graph/notation and explicit solve action; 319 JVM tests pass. | Real camera/PDF handwritten-math OCR and live Vision provider not verified here. |
| Lesson Visual Engine | Native geometry/graph scenes, saved offline scenes and chat integration; source/unit/UI tests; API 36 render captured earlier. | Live-model scene generation not established by this audit. |
| MB9Pro CN sync | Current 0.2.18 RPK builds; 10 Node tests pass. | Current RPK is offline-only; no physical bidirectional exchange evidence. |
| Wear AI Chat | No implementation claimed. | Blocked by physical transport gate; no phone AI request/response delivery path. |

## Remaining backlog (not claims of implementation)

1. Additional Visual Engine types: timelines, diagrams, physics and later science models; current scope is geometry and polynomial graphs.
2. MB9Pro CN Sync: validate a supported transport; the current offline diagnostic package is not sync.
3. Wear AI Chat: only after physically verified bidirectional transport; do not simulate the chat path.

Do not create new initiatives for the already implemented Liquid Glass, adaptive dock, graphite blur, attachment menu or Material 3 Expressive work; consult the existing code and feature matrix for their actual status.

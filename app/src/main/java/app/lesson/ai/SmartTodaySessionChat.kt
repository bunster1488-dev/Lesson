@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.ai

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.data.LessonDatabase
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val SMART_TODAY_ACTIONS_AI_KEY = "smart-today-actions"

private data class TutorHomework(val message: SmartTodayTutorMessage, val preview: SmartHomeworkPreview)
private data class TutorCards(val message: SmartTodayTutorMessage, val drafts: List<StudyPackCardDraft>, val deckId: Long?)

private val homeworkCommands = Regex(
    "задал[аио]?|задано|добав.{0,28}(домаш|домашк|задани|номер)|" +
        "запиш.{0,28}(домаш|задани|номер)|закончи[лмв]|выполни[лмв]|сдела[лл].{0,28}(номер|упражнени|задани|домаш)|" +
        "(?:add|update|mark|finished|completed|assigned).{0,30}(?:homework|assignment|exercise|problem|question|#|\\d)|" +
        "(?:am terminat|am rezolvat|adaugă|am primit|notează).{0,30}(?:tem|exerciț|exerciţ|problem|număr|\\d)",
    RegexOption.IGNORE_CASE,
)

internal fun isSmartHomeworkCommand(text: String): Boolean = homeworkCommands.containsMatchIn(text.take(2_000))

@Composable
internal fun SmartTodaySessionChat(
    run: SmartRun,
    state: SmartTodayState,
    vm: SmartTodayViewModel,
    onManageProvider: () -> Unit,
    onOpenTextbook: ((Long, Int) -> Unit)?,
    cloudAccess: ChatCloudAccess?,
    onCloudAccess: (ChatCloudAccess?) -> Unit,
    chatModelId: String?,
    onChatModel: (String) -> Unit,
    webResearch: Boolean,
    onWebResearch: (Boolean) -> Unit,
    onShowTasks: () -> Unit,
) {
    val step = run.step ?: return
    val context = LocalContext.current
    val words = LocalWords.current
    val ai: AiViewModel = viewModel(key = SMART_TODAY_ACTIONS_AI_KEY)
    val aiState by ai.state.collectAsStateWithLifecycle()
    val actions = remember(context) { SmartTodayActions(LessonDatabase.get(context)) }
    val store = remember(context) { LessonChatStore(context) }
    val decks by actions.decks.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val currentRun by rememberUpdatedState(run)
    var homework by remember(run.startedAt, run.position) { mutableStateOf<TutorHomework?>(null) }
    var readyToComplete by remember(run.startedAt, run.position) {
        mutableStateOf<Pair<SmartTodayTutorMessage, SmartHomeworkReceipt>?>(null)
    }
    var cards by remember(run.startedAt, run.position) { mutableStateOf<TutorCards?>(null) }
    var preparingCards by remember(run.startedAt, run.position) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val candidate = state.catalog.firstOrNull { it.id == step.targetId }
    val subject = step.subjectName ?: state.subjects.firstOrNull { it.id == step.subjectId }?.name
        ?: words.t("General study", "Общая подготовка", "Studiu general")
    val assignment = candidate?.instructions?.takeIf(String::isNotBlank)
        ?: step.detail?.takeIf(String::isNotBlank) ?: step.title.orEmpty()
    val tutor = SmartTodayTutorContext(run.startedAt, run.position, step.subjectId, subject, assignment,
        step.plannedMinutes, run.events.filter { it.stepIndex == run.position }.map { "${it.kind.name}: ${it.title}" },
        homeworkId = step.assignmentId()?.takeIf { step.isHomework() })
    val failure = words.t("Lesson could not save the change.", "Не удалось сохранить изменение.", "Lesson nu a putut salva modificarea.")
    val stale = words.t("The assignment changed. Ask again to review its current version.",
        "Задание изменилось. Повтори запрос для актуальной версии.", "Tema s-a schimbat. Repetă cererea pentru versiunea curentă.")

    LaunchedEffect(ai) { ai.refreshChatProvider() }

    fun isCurrentStep(step: SmartTodayTutorContext): Boolean {
        val latest = vm.state.value.run ?: return false
        return !latest.finished && latest.startedAt == step.sessionStartedAt && latest.position == step.stepIndex
    }

    fun notify(text: String) {
        scope.launch { snackbar.showSnackbar(text, duration = SnackbarDuration.Short) }
    }

    suspend fun reportCards(message: SmartTodayTutorMessage, text: String) {
        if (message.question.isNotBlank()) store.answer(message.session.chatId, message.turnId, text)
        else notify(text)
    }

    val tutorActions = SmartTodayTutorActions(
        cloudAccess = cloudAccess,
        onCloudAccess = onCloudAccess,
        chatModelId = chatModelId,
        onChatModel = onChatModel,
        webResearch = webResearch,
        onWebResearch = onWebResearch,
        isCurrentStep = { isCurrentStep(tutor) },
        onMessage = { message ->
            if (!isSmartHomeworkCommand(message.question)) false
            else {
                if (ai.state.value.busy || saving || homework != null) {
                    store.answer(message.session.chatId, message.turnId, words.t(
                        "Finish reviewing the current change first.", "Сначала проверь текущее изменение.",
                        "Verifică mai întâi modificarea curentă.",
                    ))
                } else {
                    val activeId = currentRun.step?.takeIf { it.isHomework() }?.assignmentId()
                    ai.generate(
                        actions.homeworkInput(message.question, message.session.subjectId, activeId, compact = !message.remote),
                        gpu = false, mode = AiMode.HOMEWORK_ACTION_RESOLVER, context = message.studyContext.copy(sources = emptyList()),
                        allowRemote = message.remote, requireRemote = message.remote, chatRemoteProfile = message.remoteProfile,
                        chatId = message.session.chatId,
                        saveInterrupted = { _, reason -> store.interrupt(message.session.chatId, message.turnId, "", reason) },
                        saveStructured = { result ->
                            val proposal = actions.previewHomework(result, activeId)
                            val clarification = (result.blocks.singleOrNull()?.content as? AiBlockContent.Text)?.text
                            withContext(Dispatchers.Main.immediate) {
                                if (!isCurrentStep(message.session)) {
                                    store.answer(message.session.chatId, message.turnId, stale)
                                } else if (proposal != null) {
                                    homework = TutorHomework(message, proposal)
                                } else {
                                    store.answer(message.session.chatId, message.turnId, clarification ?: stale)
                                }
                            }
                        },
                    )
                }
                true
            }
        },
        onQuizCompleted = { id, topic, correct, total ->
            if (total > 0) check(vm.recordStudyEvent(run.startedAt,
                SmartStudyEvent(id, SmartEventKind.QUIZ_COMPLETED, topic, run.position, count = total, correct = correct)))
        },
        onFlashcards = { message ->
            val typed = message.question.isNotBlank()
            val exchanges = message.exchanges.filter { !it.tutorOpening && !it.flashcardRequest &&
                it.interruption == null && !isSmartHomeworkCommand(it.question) }
            when {
                !isCurrentStep(message.session) -> reportCards(message, stale)
                !typed && exchanges.isEmpty() -> notify(words.t(
                    "Study a topic in the chat first.", "Сначала разбери тему в чате.", "Studiază întâi un subiect în conversație.",
                ))
                preparingCards || ai.state.value.busy || saving || cards != null || homework != null ->
                    reportCards(message, words.t("Finish reviewing the current suggestion first.",
                        "Сначала проверь текущее предложение.", "Verifică mai întâi sugestia curentă."))
                else -> {
                    preparingCards = true
                    try {
                        val input = actions.flashcardsInput(exchanges, words.language, compact = !message.remote,
                            request = message.question)
                        if (!isCurrentStep(message.session)) {
                            reportCards(message, stale)
                        } else {
                            ai.generate(
                                input, gpu = false, mode = AiMode.SESSION_FLASHCARDS,
                                context = if (typed) message.studyContext else message.studyContext.copy(sources = emptyList()),
                                attachments = message.attachments,
                                includeVisualBookPages = typed && message.remote,
                                smartToday = message.session.takeIf { typed }?.let { SmartTodayTutorInput(it, opening = false) },
                                allowRemote = message.remote, requireRemote = message.remote, chatRemoteProfile = message.remoteProfile,
                                chatId = message.session.chatId,
                                saveStructured = { result ->
                                    val proposed = actions.cardDrafts(result)
                                    withContext(Dispatchers.Main.immediate) {
                                        if (!isCurrentStep(message.session)) reportCards(message, stale)
                                        else if (proposed.isNotEmpty()) {
                                            cards = TutorCards(message, proposed, actions.suggestedDeckId(result))
                                        } else {
                                            val clarification = (result.blocks.singleOrNull()?.content as? AiBlockContent.Text)?.text
                                            reportCards(message, clarification ?: words.t(
                                                "More study material is needed.", "Для карточек нужно больше материала.",
                                                "Pentru fișe este necesar mai mult material.",
                                            ))
                                        }
                                    }
                                },
                                saveInterrupted = if (typed) { _, reason ->
                                    store.interrupt(message.session.chatId, message.turnId, "", reason)
                                } else null,
                            )
                            if (typed && !ai.state.value.busy && ai.state.value.problem != null) {
                                store.interrupt(message.session.chatId, message.turnId, "", "FLASHCARDS_UNAVAILABLE")
                            }
                        }
                    } finally {
                        preparingCards = false
                    }
                }
            }
        },
    )

    Box(Modifier.fillMaxSize().testTag("smart-today-session")) {
        LessonChatScreen(
            onManageProvider = onManageProvider,
            smartToday = tutor, smartTodayActions = tutorActions, onOpenTextbook = onOpenTextbook,
            smartTodayActionBusy = preparingCards || aiState.busy || cards != null || saving,
            smartTodayHeader = { keyboardVisible, tools ->
                SmartTutorHeader(run, subject, assignment, state.working || saving, keyboardVisible, vm::pause, onShowTasks, tools)
                readyToComplete?.let { (message, receipt) ->
                    LessonTextButton(onClick = {
                        scope.launch {
                            val proposal = AiBlockContent.HomeworkAction(AiHomeworkIntent.COMPLETE,
                                receipt.after.subjectId, receipt.after.id, "", emptyList(), null)
                            val preview = actions.previewHomework(proposal, receipt.after.id)
                            if (preview == null) notify(stale)
                            else homework = TutorHomework(message.copy(turnId = "complete:${message.turnId}"), preview)
                        }
                    }, modifier = Modifier.padding(horizontal = 16.dp), enabled = !saving) {
                        Text(words.t("Mark the whole assignment complete", "Отметить всё задание выполненным",
                            "Marchează întreaga temă ca finalizată"))
                    }
                }
                if (aiState.busy) SmartSuggestionProgress { ai.cancelChatReply(tutor.chatId) }
                if (!aiState.busy && aiState.problem != null) {
                    Text(words.t("AI suggestion unavailable. Check the provider and retry.",
                        "Предложение ИИ недоступно. Проверь провайдера и повтори запрос.",
                        "Sugestia AI nu este disponibilă. Verifică furnizorul și reîncearcă."),
                        Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
            },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter))
    }

    homework?.let { pending ->
        SmartHomeworkDialog(pending.preview, saving, onCancel = {
            homework = null
            scope.launch {
                store.answer(pending.message.session.chatId, pending.message.turnId,
                    words.t("Planner change dismissed.", "Изменение в плане отменено.", "Modificarea planului a fost anulată."))
            }
        }, onApply = {
            saving = true
            scope.launch {
                try {
                    if (!isCurrentStep(pending.message.session)) {
                        homework = null
                        notify(stale)
                        return@launch
                    }
                    val eventId = "homework:${pending.message.turnId}:${pending.preview.action.name}"
                    val receipt = withContext(NonCancellable) {
                        val saved = actions.applyHomework(pending.preview) ?: return@withContext null
                        vm.recordStudyEvent(run.startedAt, SmartStudyEvent(eventId, saved.eventKind(), saved.after.text,
                            run.position, saved.after.id, saved.exercises.size.coerceAtLeast(1)))
                        val status = when {
                            saved.after.completed -> words.t("Marked complete in Planner.", "Отмечено выполненным в плане.", "Marcată ca finalizată în plan.")
                            saved.action == AiHomeworkIntent.PARTIAL ->
                                words.t("Exercise progress saved in Planner.", "Прогресс по упражнениям сохранён в плане.", "Progresul exercițiilor a fost salvat în plan.")
                            else -> words.t("Saved in Planner.", "Сохранено в плане.", "Salvat în plan.")
                        }
                        store.answer(pending.message.session.chatId, pending.message.turnId, status)
                        saved
                    }
                    homework = null
                    if (receipt == null) {
                        store.answer(pending.message.session.chatId, pending.message.turnId, stale)
                        notify(stale)
                        return@launch
                    }
                    if (receipt.after.completed) readyToComplete = null
                    else if (receipt.action == AiHomeworkIntent.PARTIAL && pending.preview.allStepsDone) {
                        readyToComplete = pending.message to receipt
                    }
                    saving = false
                    if (snackbar.showSnackbar(words.t("Planner updated", "План обновлён", "Plan actualizat"),
                            words.t("Undo", "Отменить", "Anulează"), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                        withContext(NonCancellable) {
                            if (actions.undoHomework(receipt)) {
                                vm.removeStudyEvent(run.startedAt, eventId)
                                if (readyToComplete?.second == receipt) readyToComplete = null
                                store.answer(pending.message.session.chatId, pending.message.turnId,
                                    words.t("Planner change undone.", "Изменение в плане отменено.", "Modificarea planului a fost anulată."))
                            } else notify(stale)
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    notify(failure)
                } finally {
                    saving = false
                }
            }
        })
    }
    cards?.let { pending ->
        SmartCardsDialog(actions, decks, pending.drafts, pending.deckId, subject, saving, onCancel = {
            cards = null
            if (pending.message.question.isNotBlank()) scope.launch {
                reportCards(pending.message, words.t("Flashcard draft dismissed.", "Черновик карточек отменён.", "Ciorna fișelor a fost anulată."))
            }
        },
            onSave = { drafts, deckId, name ->
                saving = true
                scope.launch {
                    try {
                        if (!isCurrentStep(pending.message.session)) {
                            cards = null
                            reportCards(pending.message, stale)
                            return@launch
                        }
                        val count = withContext(NonCancellable) {
                            val receipt = actions.saveCards(drafts, deckId, name) ?: return@withContext null
                            if (receipt.count > 0) vm.recordStudyEvent(run.startedAt,
                                SmartStudyEvent("cards:${pending.message.turnId}", SmartEventKind.CARDS_SAVED,
                                    subject, run.position, receipt.deckId, receipt.count))
                            receipt.count
                        }
                        if (count == null) notify(failure)
                        else {
                            cards = null
                            reportCards(pending.message, words.t("Cards saved: $count", "Сохранено карточек: $count", "Fișe salvate: $count"))
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        notify(failure)
                    } finally {
                        saving = false
                    }
                }
            },
        )
    }
}

@Composable
internal fun SmartSuggestionProgress(onCancel: () -> Unit) {
    val words = LocalWords.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            SmartDetail(words.t("Preparing a suggestion…", "Готовим предложение…", "Pregătim o sugestie…"), maxLines = 2)
        }
        LessonTextButton(onClick = onCancel) { Text(words.cancel) }
    }
}

private fun SmartHomeworkReceipt.eventKind(): SmartEventKind = when (action) {
    AiHomeworkIntent.ADD -> SmartEventKind.HOMEWORK_ADDED
    AiHomeworkIntent.UPDATE -> SmartEventKind.HOMEWORK_UPDATED
    AiHomeworkIntent.PARTIAL -> SmartEventKind.HOMEWORK_PARTIAL
    AiHomeworkIntent.COMPLETE -> SmartEventKind.HOMEWORK_COMPLETED
}

@Composable
private fun SmartTutorHeader(
    run: SmartRun, subject: String, assignment: String, working: Boolean, keyboardVisible: Boolean,
    onPause: () -> Unit, onShowTasks: () -> Unit, tools: @Composable () -> Unit,
) {
    val words = LocalWords.current
    var expanded by rememberSaveable(run.startedAt, run.position) { mutableStateOf(false) }
    val showDetails = expanded && !keyboardVisible
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp)
                .testTag("smart-today-session-details")
                .clickable(enabled = !keyboardVisible) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(subject, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SmartSessionTimer(run, compact = true)
            }
            if (!keyboardVisible) Icon(
                if (showDetails) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (showDetails) words.t("Hide session details", "Свернуть подготовку", "Restrânge detaliile sesiunii")
                else words.t("Show session details", "Развернуть подготовку", "Extinde detaliile sesiunii"),
                modifier = Modifier.size(20.dp),
            )
        }
        LessonIconButton(onClick = onShowTasks, modifier = Modifier.testTag("smart-today-session-tasks")) {
            Icon(Icons.Outlined.Checklist, words.t("Tasks", "Задания", "Sarcini"), modifier = Modifier.size(20.dp))
        }
        tools()
    }
    if (showDetails) SmartPanel(Modifier.testTag("smart-today-session-expanded")) {
        val index = run.position + 1
        val total = run.plan.steps.size
        SmartDetail(words.t("Step $index of $total", "Шаг $index из $total", "Pasul $index din $total"))
        if (assignment.isNotBlank()) SmartDetail(assignment, maxLines = 3)
        val next = run.plan.steps.drop(index).firstNotNullOfOrNull {
            it.subjectName?.takeUnless { name -> name == subject }
        }
        if (next != null) SmartDetail(words.t("Next subject: $next", "Следующий предмет: $next", "Următoarea materie: $next"), maxLines = 1)
        LinearProgressIndicator(progress = { index.toFloat() / total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
        LessonTextButton(onPause, enabled = !working, modifier = Modifier.testTag("smart-today-tutor-pause")) {
            Text(words.t("Take a break", "Сделать перерыв", "Ia o pauză"))
        }
    }
}

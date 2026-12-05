@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.ai

import app.lesson.visual.VisualLessonCard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonHeader
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import app.lesson.ui.Words
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val smartDurations = listOf(5, 10, 15, 20, 30)
private val smartCustomDuration = 1..120

@Composable
internal fun SmartTodayCard(vm: SmartTodayViewModel, onOpen: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val words = LocalWords.current
    val run = state.run?.takeUnless { it.finished }
    val snoozed = smartSnoozed(state.snoozedUntil)
    if (state.hidden || snoozed) return
    val plan = run?.plan ?: state.plan ?: return
    val step = plan.steps.getOrNull(run?.position ?: 0)
    val candidate = step?.let { target -> state.candidates.firstOrNull { it.id == target.targetId } }
    var menu by remember { mutableStateOf(false) }
    SmartPanel(Modifier.testTag("smart-today-card")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(words.smartTitle(), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Box {
                LessonIconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreVert, words.t("Smart Today options", "Настройки плана на сегодня", "Opțiuni pentru planul de azi"))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(words.smartPostpone()) },
                        onClick = { menu = false; vm.postpone() },
                    )
                    DropdownMenuItem(
                        text = { Text(words.smartHide()) },
                        onClick = { menu = false; vm.hide() },
                    )
                }
            }
        }
        val duration = words.smartMinutes(plan.steps.sumOf { it.minutes })
        val details = if (run == null) words.t(
            "$duration · ${plan.steps.size} ${if (plan.steps.size == 1) "step" else "steps"}",
            "$duration · шагов: ${plan.steps.size}",
            "$duration · pași: ${plan.steps.size}",
        ) else words.smartStepPosition(run.position + 1, plan.steps.size)
        SmartDetail(listOfNotNull(details, candidate?.let { words.smartActivity(it.kind) }, candidate?.title).joinToString(" · "), maxLines = 2)
        if (run == null) {
            val reason = plan.reason.ifBlank {
                if (state.freeMinutes != null) words.t(
                    "These steps fit before your next class.",
                    "Эти шаги помещаются в перерыв до следующего урока.",
                    "Acești pași încap înainte de următoarea lecție.",
                ) else words.t(
                    "These steps fit your study time.",
                    "Эти шаги помещаются в выбранное время.",
                    "Acești pași se încadrează în timpul ales.",
                )
            }
            SmartDetail(reason, maxLines = 2)
        }
        LessonButton(
            onClick = { if (run == null) vm.start(); onOpen() },
            modifier = Modifier.fillMaxWidth().testTag("smart-today-open"),
        ) {
            Text(if (run == null) words.t("Start preparing", "Начать подготовку", "Începe pregătirea") else words.smartResume())
        }
        if (run == null) LessonTextButton(onOpen, modifier = Modifier.fillMaxWidth().testTag("smart-today-configure")) {
            Text(words.t("View plan", "Посмотреть план", "Vezi planul"))
        }
    }
}

@Composable
internal fun SmartTodayScreen(
    vm: SmartTodayViewModel,
    onBack: () -> Unit,
    onManageProvider: () -> Unit,
) {
    val words = LocalWords.current
    val state by vm.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val ai: AiViewModel = viewModel(key = "smart-today-ai")
    val aiState by ai.state.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(false) }
    var useRemote by rememberSaveable { mutableStateOf(false) }
    var customTime by rememberSaveable { mutableStateOf<String?>(null) }
    val remote = useRemote && aiState.remoteEnabled
    val active = state.run?.takeUnless { it.finished }
    val snoozed = smartSnoozed(state.snoozedUntil)
    val durationValid = customTime?.let { value -> value.toIntOrNull()?.let { it in smartCustomDuration } == true } ?: true
    LaunchedEffect(ai) { ai.refreshChatProvider() }
    fun back() {
        if (history) history = false else onBack()
    }
    BackHandler(onBack = ::back)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LessonHeader(if (history) words.smartHistory() else words.smartTitle()) {
                LessonIconButton(onClick = ::back) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.t("Back", "Назад", "Înapoi"))
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxSize().testTag("smart-today-screen"),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (history) {
                    if (state.history.isEmpty()) item {
                        SmartPanel { SmartDetail(words.t("No sessions yet.", "Сессий пока нет.", "Nicio sesiune încă.")) }
                    }
                    items(state.history, key = { it.startedAt }) { run ->
                        SmartHistoryEntry(run)
                    }
                } else {
                    if (state.hidden || snoozed) item {
                        SmartPanel {
                            SmartDetail(if (state.hidden) words.t(
                                "The card is hidden from Today.",
                                "Карточка скрыта на экране «Сегодня».",
                                "Cardul este ascuns din ecranul Astăzi.",
                            ) else words.t(
                                "The card is postponed.",
                                "Карточка отложена.",
                                "Cardul este amânat.",
                            ))
                            LessonOutlinedButton(vm::show, modifier = Modifier.fillMaxWidth()) {
                                Text(words.t("Show in Today", "Показать на экране «Сегодня»", "Arată în Astăzi"))
                            }
                        }
                    }
                    if (!message.isNullOrBlank()) item {
                        Text(
                            words.smartMessage(message.orEmpty()),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (message == null && aiState.problem != null) item {
                        Text(
                            words.t(
                                "The AI provider could not complete the request.",
                                "Провайдер AI не смог выполнить запрос.",
                                "Furnizorul AI nu a putut finaliza cererea.",
                            ),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (active != null) {
                        item(key = "current-smart-step") {
                            SmartActiveStep(active, state, vm)
                        }
                        item(key = "smart-exercise") {
                            SmartExercise(active, aiState, state.working, useRemote, { useRemote = it }, vm, ai, remote, onManageProvider)
                        }
                    } else {
                        state.run?.takeIf { it.finished }?.let { latest ->
                            item {
                                SmartPanel {
                                    SmartHeading(words.t("Last session", "Последняя сессия", "Ultima sesiune"))
                                    SmartSessionSummary(latest)
                                }
                            }
                        }
                        item(key = "smart-options") {
                            SmartConfiguration(state, customTime, { customTime = it }, vm::setOptions)
                        }
                        item(key = "smart-plan") {
                            SmartPlanPreview(state, enabled = durationValid, onStart = vm::start)
                        }
                        if (state.plan != null || aiState.busy) item {
                            SmartProviderControls(aiState, useRemote, { useRemote = it }, onManageProvider) {
                                if (aiState.busy) {
                                    SmartAiWorking(ai::cancel)
                                } else {
                                    LessonOutlinedButton(
                                        onClick = { vm.refresh(ai, remote, force = true) },
                                        modifier = Modifier.fillMaxWidth().testTag("smart-today-refresh-ai"),
                                        enabled = durationValid && state.ready,
                                    ) { Text(words.t("Generate with AI", "Составить с AI", "Generează cu AI")) }
                                }
                            }
                        }
                    }
                    item {
                        LessonTextButton(onClick = { history = true }, modifier = Modifier.fillMaxWidth().testTag("smart-today-history")) {
                            Text(words.smartHistory())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartConfiguration(
    state: SmartTodayState,
    customTime: String?,
    onCustomTime: (String?) -> Unit,
    onOptions: (SmartOptions) -> Unit,
) {
    val words = LocalWords.current
    val options = state.options
    val custom = customTime != null || options.minutes !in smartDurations
    val input = customTime ?: options.minutes.toString()
    val customMinutes = input.toIntOrNull()?.takeIf { it in smartCustomDuration }
    SmartPanel {
        SmartHeading(words.t("Time to study", "Время на учёбу", "Timp pentru studiu"))
        state.freeMinutes?.let { free ->
            SmartDetail(words.t(
                "${words.smartMinutes(free)} until the next class",
                "${words.smartMinutes(free)} до следующего урока",
                "${words.smartMinutes(free)} până la următoarea lecție",
            ))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            smartDurations.forEach { minutes ->
                FilterChip(
                    selected = !custom && options.minutes == minutes,
                    onClick = { onCustomTime(null); onOptions(options.copy(minutes = minutes)) },
                    enabled = state.ready,
                    label = { Text(words.smartMinutes(minutes)) },
                )
            }
            FilterChip(
                selected = custom,
                onClick = { onCustomTime(input) },
                enabled = state.ready,
                modifier = Modifier.testTag("smart-today-custom"),
                label = { Text(words.t("Custom", "Своё время", "Personalizat")) },
            )
        }
        if (custom) {
            LessonTextField(
                input,
                onValueChange = { value ->
                    val sanitized = value.filter(Char::isDigit).take(3)
                    onCustomTime(sanitized)
                    sanitized.toIntOrNull()?.takeIf { it in smartCustomDuration }?.let { onOptions(options.copy(minutes = it)) }
                },
                modifier = Modifier.fillMaxWidth().testTag("smart-today-custom-minutes"),
                label = { Text(words.t("Minutes", "Минуты", "Minute")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                enabled = state.ready,
                isError = input.isNotBlank() && customMinutes == null,
                supportingText = {
                    Text(words.t("1–120 minutes", "От 1 до 120 минут", "Între 1 și 120 de minute"))
                },
            )
        }
        SmartHeading(words.subject)
        SmartSubjectChoice(options.subjectId, state.subjects, state.ready) { onOptions(options.copy(subjectId = it)) }
        SmartHeading(words.t("Study pace", "Темп занятий", "Ritm de studiu"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !options.light,
                enabled = state.ready,
                onClick = { onOptions(options.copy(light = false)) },
                label = { Text(words.t("Normal", "Обычный", "Normal")) },
            )
            FilterChip(
                selected = options.light,
                enabled = state.ready,
                onClick = { onOptions(options.copy(light = true)) },
                label = { Text(words.t("Light", "Лёгкий", "Lejer")) },
            )
        }
    }
}

@Composable
private fun SmartSubjectChoice(current: Long?, subjects: List<SubjectEntity>, enabled: Boolean, onSubject: (Long?) -> Unit) {
    val words = LocalWords.current
    val any = words.t("Any subject", "Любой предмет", "Orice disciplină")
    var menu by remember { mutableStateOf(false) }
    Box {
        LessonOutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth(), enabled = enabled && subjects.isNotEmpty()) {
            Text(subjects.firstOrNull { it.id == current }?.name ?: any, Modifier.weight(1f))
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(any) }, onClick = { menu = false; onSubject(null) })
            subjects.forEach { subject ->
                DropdownMenuItem(text = { Text(subject.name) }, onClick = { menu = false; onSubject(subject.id) })
            }
        }
    }
}

@Composable
private fun SmartPlanPreview(state: SmartTodayState, enabled: Boolean, onStart: () -> Unit) {
    val words = LocalWords.current
    val plan = state.plan
    SmartPanel {
        SmartHeading(words.t("Your study plan", "Твой учебный план", "Planul tău de studiu"))
        if (plan == null) {
            SmartDetail(when {
                !state.ready -> words.t("Finding study material…", "Ищем учебные материалы…", "Se caută materiale de studiu…")
                state.budget < 1 -> words.smartMessage("NO_TIME")
                state.candidates.isEmpty() -> words.smartMessage("NO_ACTIONS")
                else -> words.t(
                    "No steps fit the available time.",
                    "Нет шагов, которые помещаются в доступное время.",
                    "Niciun pas nu se încadrează în timpul disponibil.",
                )
            })
        } else {
            SmartDetail(listOf(
                words.smartMinutes(plan.steps.sumOf { it.minutes }),
                if (plan.isAi) words.t("AI plan", "План AI", "Plan AI") else words.t("On-device plan", "Локальный план", "Plan pe dispozitiv"),
            ).joinToString(" · "))
            if (plan.reason.isNotBlank()) SmartDetail(plan.reason)
            plan.steps.forEachIndexed { index, step ->
                val candidate = state.candidates.firstOrNull { it.id == step.targetId }
                HorizontalDivider()
                Text(
                    "${index + 1}. ${candidate?.title ?: words.smartUnavailable()}",
                    style = MaterialTheme.typography.titleSmall,
                )
                SmartDetail(listOfNotNull(
                    candidate?.let { words.smartActivity(it.kind) },
                    words.smartMinutes(step.minutes),
                    step.goal.takeIf(String::isNotBlank),
                ).joinToString(" · "))
            }
            LessonButton(onStart, modifier = Modifier.fillMaxWidth().testTag("smart-today-start"), enabled = enabled && plan.steps.isNotEmpty()) {
                Text(words.t("Start session", "Начать сессию", "Începe sesiunea"))
            }
        }
    }
}

@Composable
private fun SmartActiveStep(run: SmartRun, state: SmartTodayState, vm: SmartTodayViewModel) {
    val words = LocalWords.current
    val step = run.plan.steps.getOrNull(run.position)
    val candidate = step?.let { target -> state.candidates.firstOrNull { it.id == target.targetId } }
    var confirmFinish by rememberSaveable { mutableStateOf(false) }
    SmartPanel {
        val stepCount = run.plan.steps.size
        val position = run.position.coerceAtMost(stepCount)
        Text(
            words.smartStepPosition((position + 1).coerceAtMost(stepCount), stepCount),
            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
        )
        if (stepCount > 0) LinearProgressIndicator(
            progress = { position.toFloat() / stepCount },
            modifier = Modifier.fillMaxWidth(),
        )
        SmartTimeRemaining(run.expiresAt)
        if (candidate != null && step != null) {
            SmartHeading(if (candidate.card == null) candidate.title else words.smartActivity(candidate.kind))
            SmartDetail(words.smartMinutes(step.minutes))
            if (step.goal.isNotBlank()) SmartDetail(step.goal)
            key(run.startedAt, run.position) {
                SmartStepInteraction(candidate, vm, enabled = !state.working)
            }
        } else {
            SmartDetail(words.smartUnavailable())
        }
        run.outcomes.lastOrNull()?.let { outcome ->
            val previous = run.plan.steps.getOrNull(run.position - 1)
            val title = state.candidates.firstOrNull { it.id == previous?.targetId }?.title
            Text(
                listOfNotNull(title, words.smartOutcome(outcome)).joinToString(" · "),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LessonTextButton(vm::skip, enabled = !state.working && step != null, modifier = Modifier.testTag("smart-today-skip")) {
                Text(words.t("Skip step", "Пропустить шаг", "Sari peste pas"))
            }
            LessonTextButton(onClick = { confirmFinish = true }, enabled = !state.working) {
                Text(words.t("End session", "Завершить сессию", "Încheie sesiunea"))
            }
        }
    }
    if (confirmFinish) AlertDialog(
        onDismissRequest = { confirmFinish = false },
        title = { Text(words.t("End this session?", "Завершить эту сессию?", "Închei această sesiune?")) },
        confirmButton = {
            LessonTextButton(onClick = { confirmFinish = false; vm.finish() }) {
                Text(words.t("End session", "Завершить сессию", "Încheie sesiunea"))
            }
        },
        dismissButton = { LessonTextButton(onClick = { confirmFinish = false }) { Text(words.cancel) } },
    )
}

@Composable
private fun SmartStepInteraction(candidate: SmartCandidate, vm: SmartTodayViewModel, enabled: Boolean) {
    val words = LocalWords.current
    if (candidate.detail.isNotBlank()) SmartDetail(candidate.detail)
    if (candidate.instructions.isNotBlank() && candidate.instructions != candidate.title) {
        SelectionContainer { Text(candidate.instructions, style = MaterialTheme.typography.bodyLarge) }
    }
    val card = candidate.card
    val block = candidate.block
    when {
        card != null -> SmartFlashcard(card, enabled) { vm.submit(rating = it) }
        block != null && StudyPackRules.isQuestion(block) -> SmartQuestion(block, enabled) { vm.submit(answer = it) }
        candidate.kind == SmartKind.HOMEWORK -> {
            LessonButton(onClick = { vm.submit(markHomework = true) }, modifier = Modifier.fillMaxWidth().testTag("smart-today-homework-done"), enabled = enabled) {
                Text(words.t("Mark assignment complete", "Отметить задание выполненным", "Marchează tema ca finalizată"))
            }
            LessonTextButton(onClick = { vm.submit() }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
                Text(words.t("Continue studying", "Продолжить занятие", "Continuă studiul"))
            }
        }
        else -> {
            (block?.content as? AiBlockContent.Visual)?.let { VisualLessonCard(it.scene) }
            (block?.content as? AiBlockContent.Text)?.let { content ->
                SelectionContainer { Text(content.text, style = MaterialTheme.typography.bodyLarge) }
            }
            LessonButton(onClick = { vm.submit() }, modifier = Modifier.fillMaxWidth().testTag("smart-today-step-done"), enabled = enabled) {
                Text(words.t("Complete step", "Завершить шаг", "Finalizează pasul"))
            }
        }
    }
}

@Composable
private fun SmartFlashcard(card: LessCardsCardEntity, enabled: Boolean, onRate: (LessCardsRating) -> Unit) {
    val words = LocalWords.current
    var revealed by rememberSaveable { mutableStateOf(false) }
    Text(card.front, style = MaterialTheme.typography.titleMedium)
    if (revealed) {
        SelectionContainer { Text(card.back, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LessCardsRating.entries.forEach { rating ->
                LessonOutlinedButton(onClick = { onRate(rating) }, enabled = enabled) { Text(words.smartRating(rating)) }
            }
        }
    } else {
        LessonButton(onClick = { revealed = true }, modifier = Modifier.fillMaxWidth().testTag("smart-today-reveal")) {
            Text(words.t("Show answer", "Показать ответ", "Arată răspunsul"))
        }
    }
}

@Composable
private fun SmartExercise(
    run: SmartRun,
    aiState: AiState,
    working: Boolean,
    useRemote: Boolean,
    onRemote: (Boolean) -> Unit,
    vm: SmartTodayViewModel,
    ai: AiViewModel,
    remote: Boolean,
    onManageProvider: () -> Unit,
) {
    val words = LocalWords.current
    val block = run.exercise
    val canGenerate = smartSnoozed(run.expiresAt - 60_000L)
    SmartPanel {
        SmartHeading(words.t("Optional AI exercise", "Дополнительное упражнение AI", "Exercițiu AI opțional"))
        val outcome = run.exerciseOutcome
        when {
            outcome != null -> {
                Text(words.smartOutcome(outcome), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (block != null && outcome != SmartOutcome.PENDING) {
                    StudyPackRules.explanation(block).takeIf(String::isNotBlank)?.let { SmartDetail(it) }
                }
            }
            block != null && StudyPackRules.isQuestion(block) -> {
                key(run.startedAt, run.position, block) {
                    SmartQuestion(block, !working, vm::submitExercise)
                }
            }
            else -> SmartProviderControls(aiState, useRemote, onRemote, onManageProvider) {
                if (aiState.busy) {
                    SmartAiWorking(ai::cancel)
                } else {
                    LessonOutlinedButton(
                        onClick = { vm.exercise(ai, remote) },
                        modifier = Modifier.fillMaxWidth().testTag("smart-today-exercise"),
                        enabled = !working && canGenerate,
                    ) {
                        Text(words.t("Generate exercise", "Создать упражнение", "Generează exercițiul"))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartProviderControls(
    aiState: AiState,
    useRemote: Boolean,
    onRemote: (Boolean) -> Unit,
    onManageProvider: () -> Unit,
    content: @Composable () -> Unit,
) {
    val words = LocalWords.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (aiState.remoteEnabled) {
            FilterChip(
                selected = useRemote,
                onClick = { onRemote(!useRemote) },
                enabled = !aiState.busy,
                label = { Text(words.t("Use cloud AI", "Использовать облачный AI", "Folosește AI în cloud")) },
            )
            if (useRemote) SmartDetail(words.t(
                "Shares short study titles, deadlines and progress with this provider.",
                "Провайдер получит короткие названия материалов, сроки и прогресс.",
                "Trimite acestui furnizor titluri scurte, termene și progres.",
            ))
        }
        if (aiState.modelBytes > 0 || (aiState.remoteEnabled && useRemote) || aiState.busy) {
            content()
        } else {
            SmartDetail(words.t(
                "Set up an AI provider to generate study material.",
                "Настрой провайдера AI, чтобы создавать учебные материалы.",
                "Configurează un furnizor AI pentru a genera materiale de studiu.",
            ))
            LessonTextButton(onManageProvider, modifier = Modifier.fillMaxWidth()) {
                Text(words.t("AI settings", "Настройки AI", "Setări AI"))
            }
        }
    }
}

@Composable
private fun SmartAiWorking(onCancel: () -> Unit) {
    val words = LocalWords.current
    Text(
        words.t("Generating with AI…", "AI готовит материалы…", "Se generează cu AI…"),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
    )
    if (!LocalLessonReducedMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
    LessonTextButton(onCancel, modifier = Modifier.fillMaxWidth()) { Text(words.cancel) }
}

@Composable
private fun SmartQuestion(block: AiBlock, enabled: Boolean, onAnswer: (List<String>) -> Unit) {
    val words = LocalWords.current
    var choice by rememberSaveable { mutableIntStateOf(-1) }
    var written by rememberSaveable { mutableStateOf("") }
    var matches by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val content = block.content
    val answer = when (content) {
        is AiBlockContent.Quiz -> listOf(choice.toString()).takeIf { choice in content.options.indices }
        is AiBlockContent.Open -> written.trim().takeIf(String::isNotEmpty)?.let(::listOf)
        is AiBlockContent.Match -> matches.takeIf { it.size == content.pairs.size && it.all(String::isNotBlank) }
        else -> null
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (content) {
            is AiBlockContent.Quiz -> {
                Text(content.question, style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    content.options.forEachIndexed { index, option ->
                        Surface(
                            color = if (choice == index) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(choice == index, enabled = enabled, role = Role.RadioButton, onClick = { choice = index })
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RadioButton(choice == index, onClick = null, enabled = enabled)
                                Text(option, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
            is AiBlockContent.Open -> {
                Text(content.question, style = MaterialTheme.typography.titleMedium)
                LessonTextField(
                    written,
                    onValueChange = { written = it.take(2_000) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    label = { Text(words.t("Your answer", "Твой ответ", "Răspunsul tău")) },
                    minLines = 2,
                    maxLines = 6,
                )
            }
            is AiBlockContent.Match -> SmartMatching(content.pairs, matches, enabled) { matches = it }
            else -> Unit
        }
        LessonButton(
            onClick = { answer?.let(onAnswer) },
            modifier = Modifier.fillMaxWidth().testTag("smart-today-answer"),
            enabled = enabled && answer != null,
        ) {
            Text(words.t("Submit answer", "Ответить", "Trimite răspunsul"))
        }
    }
}

@Composable
private fun SmartMatching(pairs: List<Pair<String, String>>, matches: List<String>, enabled: Boolean, onChange: (List<String>) -> Unit) {
    val words = LocalWords.current
    val choices = remember(pairs) {
        val original = pairs.map { it.second }
        val shuffled = original.shuffled()
        if (shuffled == original && original.size > 1) original.drop(1) + original.first() else shuffled
    }
    var opened by remember { mutableIntStateOf(-1) }
    SmartDetail(words.t("Match each entry.", "Подбери соответствие для каждой строки.", "Asociază fiecare element."))
    pairs.forEachIndexed { index, (left, _) ->
        val match = matches.getOrNull(index).orEmpty()
        Text(left, style = MaterialTheme.typography.titleSmall)
        Box {
            LessonOutlinedButton(onClick = { opened = index }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
                Text(match.ifBlank {
                    words.t("Choose a match", "Выбрать соответствие", "Alege asocierea")
                }, Modifier.weight(1f))
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(expanded = opened == index, onDismissRequest = { opened = -1 }) {
                choices.forEach { right ->
                    DropdownMenuItem(text = { Text(right) }, onClick = {
                        onChange(List(pairs.size) { position ->
                            if (position == index) right
                            else matches.getOrNull(position).orEmpty().takeUnless { it == right }.orEmpty()
                        })
                        opened = -1
                    })
                }
            }
        }
    }
}

@Composable
private fun SmartHistoryEntry(run: SmartRun) {
    val words = LocalWords.current
    val formattedDate = remember(run.startedAt, words.language) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(words.locale)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(run.startedAt))
    }
    SmartPanel {
        SmartHeading(formattedDate)
        SmartSessionSummary(run)
    }
}

@Composable
private fun SmartSessionSummary(run: SmartRun) {
    val words = LocalWords.current
    val total = run.plan.steps.size
    val done = run.outcomes.count { it != SmartOutcome.SKIPPED && it != SmartOutcome.UNAVAILABLE }
    SmartDetail(listOf(
        words.smartMinutes(run.plan.steps.sumOf { it.minutes }),
        words.t("$done of $total steps done", "Выполнено шагов: $done из $total", "$done din $total pași finalizați"),
    ).joinToString(" · "))
    if (run.outcomes.isNotEmpty()) SmartDetail(
        run.outcomes.mapIndexed { index, outcome -> "${index + 1}. ${words.smartOutcome(outcome)}" }.joinToString(" · "),
    )
    if (run.extraOutcomes.isNotEmpty()) SmartDetail(
        words.t("AI exercises", "Упражнения AI", "Exerciții AI") + " · " +
            run.extraOutcomes.joinToString(" · ") { words.smartOutcome(it) },
    )
}

@Composable
private fun SmartPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun SmartHeading(value: String) {
    Text(value, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SmartDetail(value: String, maxLines: Int = Int.MAX_VALUE) {
    Text(
        value,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun secondsUntil(epochMillis: Long): Long = ((epochMillis - System.currentTimeMillis() + 999L) / 1_000L).coerceAtLeast(0L)

@Composable
private fun smartSnoozed(until: Long): Boolean {
    val pending by produceState(until > System.currentTimeMillis(), until) {
        value = until > System.currentTimeMillis()
        if (value) delay((until - System.currentTimeMillis()).coerceAtLeast(0L))
        value = false
    }
    return pending
}

@Composable
private fun SmartTimeRemaining(expiresAt: Long) {
    val words = LocalWords.current
    val reducedMotion = LocalLessonReducedMotion.current
    val seconds by produceState(secondsUntil(expiresAt), expiresAt, reducedMotion) {
        value = secondsUntil(expiresAt)
        while (value > 0) {
            val interval = if (reducedMotion) (value - 1) % 60 + 1 else 1
            delay(interval * 1_000L)
            value = secondsUntil(expiresAt)
        }
    }
    SmartDetail(if (seconds > 0) words.smartRemaining(seconds, reducedMotion) else words.t(
        "Time is up", "Время вышло", "Timpul a expirat",
    ))
}

private fun Words.smartTitle() = t("Smart Today", "Умный план на сегодня", "Plan inteligent pentru azi")
private fun Words.smartHistory() = t("Session history", "История занятий", "Istoricul sesiunilor")
private fun Words.smartResume() = t("Resume session", "Продолжить сессию", "Reia sesiunea")
private fun Words.smartHide() = t("Hide from Today", "Скрыть с экрана «Сегодня»", "Ascunde din Astăzi")
private fun Words.smartPostpone() = t("Postpone", "Отложить", "Amână")
private fun Words.smartUnavailable() = t("Study material unavailable", "Материал недоступен", "Material indisponibil")
private fun Words.smartMinutes(minutes: Int) = t("$minutes min", "$minutes мин", "$minutes min")
private fun Words.smartStepPosition(index: Int, count: Int) = t("Step $index of $count", "Шаг $index из $count", "Pasul $index din $count")

private fun Words.smartActivity(kind: SmartKind): String = when (kind) {
    SmartKind.HOMEWORK -> t("Homework", "Домашнее задание", "Temă")
    SmartKind.EXAM -> t("Test preparation", "Подготовка к контрольной", "Pregătire pentru test")
    SmartKind.CARDS -> t("Review a card", "Повторение карточки", "Repetă o fișă")
    SmartKind.MISTAKES -> t("Review a mistake", "Работа над ошибкой", "Revizuiește o greșeală")
    SmartKind.PRACTICE -> t("Practice", "Тренировка", "Exersare")
    SmartKind.EXPLAIN -> t("Read an explanation", "Чтение объяснения", "Citește o explicație")
}

private fun Words.smartRemaining(seconds: Long, reducedMotion: Boolean): String {
    if (reducedMotion) {
        val minutes = ((seconds + 59) / 60).toInt()
        return t("${smartMinutes(minutes)} remaining", "Осталось ${smartMinutes(minutes)}", "Mai sunt ${smartMinutes(minutes)}")
    }
    val formatter = NumberFormat.getIntegerInstance(locale).apply {
        minimumIntegerDigits = 2
        isGroupingUsed = false
    }
    val time = "${seconds / 60}:${formatter.format(seconds % 60)}"
    return t("$time remaining", "Осталось $time", "Timp rămas: $time")
}

private fun Words.smartRating(rating: LessCardsRating): String = when (rating) {
    LessCardsRating.AGAIN -> t("Again", "Снова", "Din nou")
    LessCardsRating.HARD -> t("Hard", "Трудно", "Greu")
    LessCardsRating.GOOD -> t("Good", "Хорошо", "Bine")
    LessCardsRating.EASY -> t("Easy", "Легко", "Ușor")
}

private fun Words.smartOutcome(outcome: SmartOutcome): String = when (outcome) {
    SmartOutcome.DONE -> t("Done", "Готово", "Gata")
    SmartOutcome.CORRECT -> t("Correct", "Верно", "Corect")
    SmartOutcome.INCORRECT -> t("Incorrect", "Неверно", "Incorect")
    SmartOutcome.PARTIAL -> t("Partly correct", "Частично верно", "Parțial corect")
    SmartOutcome.PENDING -> t("Answer saved · review needed", "Ответ сохранён · нужна проверка", "Răspuns salvat · necesită verificare")
    SmartOutcome.UNAVAILABLE -> smartUnavailable()
    SmartOutcome.SKIPPED -> t("Skipped", "Пропущено", "Omis")
}

private fun Words.smartMessage(message: String): String = when (message) {
    "PLAN_CHANGED" -> t("The available material changed. Review the current plan.", "Материалы изменились. Проверь обновлённый план.", "Materialele s-au schimbat. Verifică planul actual.")
    "NO_ACTIONS" -> t("No study material is available for this selection.", "Для этого выбора нет учебных материалов.", "Nu există materiale de studiu pentru această selecție.")
    "NO_TIME" -> t("There is no time for another step before class.", "До урока не осталось времени на ещё один шаг.", "Nu mai este timp pentru un pas înainte de lecție.")
    "NO_MODEL" -> t("Set up an AI provider first.", "Сначала настрой провайдера AI.", "Mai întâi configurează un furnizor AI.")
    "INVALID_PLAN" -> t("Could not generate an AI plan. Your on-device plan is available.", "Не удалось составить план с AI. Можно открыть локальный план.", "Planul AI nu a putut fi generat. Planul de pe dispozitiv este disponibil.")
    "STORAGE" -> t("Could not save the session. Try again.", "Не удалось сохранить сессию. Попробуй ещё раз.", "Sesiunea nu a putut fi salvată. Încearcă din nou.")
    "TIME_UP" -> t("Study time is up.", "Время занятия вышло.", "Timpul de studiu a expirat.")
    "NO_EXERCISE" -> t("Could not generate an exercise for this step.", "Не удалось создать упражнение для этого шага.", "Exercițiul pentru acest pas nu a putut fi generat.")
    "INVALID_ANSWER" -> t("Check your answer and try again.", "Проверь ответ и попробуй ещё раз.", "Verifică răspunsul și încearcă din nou.")
    else -> t("Smart Today could not complete this action.", "Не удалось выполнить это действие.", "Acțiunea nu a putut fi finalizată.")
}

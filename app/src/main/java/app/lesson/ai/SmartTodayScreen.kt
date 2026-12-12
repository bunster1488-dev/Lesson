@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.ai

import android.os.SystemClock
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonOverflowMenu
import app.lesson.ui.LocalLessonPageActive
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonFilterChip
import app.lesson.ui.LessonRadioButton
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
    val candidate = step?.let { target -> (state.catalog.ifEmpty { state.candidates }).firstOrNull { it.id == target.targetId } }
    var menu by remember { mutableStateOf(false) }
    SmartPanel(Modifier.testTag("smart-today-card")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(words.smartTitle(), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Box {
                LessonIconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreVert, words.t("Smart Today options", "Настройки плана на сегодня", "Opțiuni pentru planul de azi"))
                }
                LessonOverflowMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    LessonDropdownMenuItem(
                        text = { Text(words.smartPostpone()) },
                        onClick = { menu = false; vm.postpone() },
                    )
                    LessonDropdownMenuItem(
                        text = { Text(words.smartHide()) },
                        onClick = { menu = false; vm.hide() },
                    )
                }
            }
        }
        val duration = words.smartMinutes(plan.steps.sumOf { it.plannedMinutes })
        val details = if (run == null) words.t(
            "$duration · ${plan.steps.size} ${if (plan.steps.size == 1) "step" else "steps"}",
            "$duration · шагов: ${plan.steps.size}",
            "$duration · pași: ${plan.steps.size}",
        ) else words.smartStepPosition(run.position + 1, plan.steps.size)
        SmartDetail(listOfNotNull(details, (step?.kind ?: candidate?.kind)?.let(words::smartActivity),
            step?.title ?: candidate?.title).joinToString(" · "), maxLines = 2)
        if (run == null && plan.reason.isNotBlank()) SmartDetail(plan.reason, maxLines = 2)
        if (run == null) {
            LessonButton(onClick = { vm.start(); onOpen() }, modifier = Modifier.fillMaxWidth().testTag("smart-today-open")) {
                Text(words.t("Start plan", "Начать план", "Începe planul"))
            }
            LessonTextButton(onOpen, modifier = Modifier.fillMaxWidth().testTag("smart-today-configure")) {
                Text(words.t("Customize plan", "Настроить план", "Configurează planul"))
            }
        } else {
            LessonButton(onOpen, modifier = Modifier.fillMaxWidth().testTag("smart-today-open")) {
                Text(words.t("Open session", "Открыть сессию", "Deschide sesiunea"))
            }
        }
    }
}

@Composable
internal fun SmartTodayScreen(
    vm: SmartTodayViewModel,
    onBack: () -> Unit,
    onManageProvider: () -> Unit,
    onOpenTextbook: ((Long, Int) -> Unit)? = null,
    parentHandlesBack: Boolean = false,
) {
    val words = LocalWords.current
    val state by vm.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val ai: AiViewModel = viewModel(key = "smart-today-ai")
    val aiState by ai.state.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(false) }
    var useRemote by rememberSaveable { mutableStateOf(false) }
    var customTime by rememberSaveable { mutableStateOf<String?>(null) }
    var planDraft by rememberSaveable { mutableStateOf(SmartPlanDraft()) }
    var planOptions by rememberSaveable { mutableStateOf(false) }
    var addingSubject by rememberSaveable { mutableStateOf(false) }
    val remote = useRemote && aiState.remoteEnabled
    val active = state.run?.takeUnless { it.finished }
    val finished = state.run?.takeIf { it.finished }
    var reportSession by rememberSaveable { mutableStateOf<Long?>(null) }
    var cloudAccess by rememberSaveable(active?.startedAt) { mutableStateOf<ChatCloudAccess?>(null) }
    var chatModelId by rememberSaveable(active?.startedAt) { mutableStateOf<String?>(null) }
    var webResearch by rememberSaveable(active?.startedAt) { mutableStateOf(false) }
    var showTasks by rememberSaveable(active?.startedAt, active?.position) { mutableStateOf(false) }
    var confirmFinish by rememberSaveable(active?.startedAt) { mutableStateOf(false) }
    val reportRun = finished?.takeIf { it.startedAt == reportSession }
    val tutorState = rememberSaveableStateHolder()
    val snoozed = smartSnoozed(state.snoozedUntil)
    val durationValid = customTime?.let { value -> value.toIntOrNull()?.let { it in smartCustomDuration } == true } ?: true
    val unassigned = words.t("General study", "Общая подготовка", "Studiu general")
    val editor = remember(state.plan, state.catalog, state.candidates, state.subjects, planDraft, unassigned) {
        buildSmartPlanEditor(state, planDraft, unassigned)
    }
    LaunchedEffect(active?.startedAt) {
        if (active != null) {
            planDraft = SmartPlanDraft()
            reportSession = active.startedAt
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val hasOpenInterval = active?.timing?.open != null
    LifecycleStartEffect(vm) {
        vm.checkpointTiming()
        onStopOrDispose { vm.checkpointTiming() }
    }
    LaunchedEffect(vm, lifecycle, hasOpenInterval) {
        if (hasOpenInterval) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(30_000L)
                vm.checkpointTiming()
            }
        }
    }
    LaunchedEffect(ai) { ai.refreshChatProvider() }
    fun back() {
        when {
            history -> history = false
            showTasks && active?.timingStatus == SmartTimingStatus.ACTIVE -> showTasks = false
            else -> onBack()
        }
    }
    val innerBack = history || (showTasks && active?.timingStatus == SmartTimingStatus.ACTIVE)
    BackHandler(enabled = LocalLessonPageActive.current && (innerBack || !parentHandlesBack), onBack = ::back)
    if (addingSubject) SmartAddSubjectDialog(state.subjects, onDismiss = { addingSubject = false }) { selected, text ->
        val subject = selected ?: state.subjects.firstOrNull { it.name.equals(text, ignoreCase = true) }
        val name = subject?.name ?: text
        if (active != null) vm.addStudySubject(subject?.id, name)
        else planDraft = planDraft.addStudySubject(subject, name)
        addingSubject = false
    }
    if (active != null && confirmFinish) {
        val chatAi: AiViewModel = viewModel(key = LESSON_CHAT_AI_KEY)
        val actionsAi: AiViewModel = viewModel(key = SMART_TODAY_ACTIONS_AI_KEY)
        LessonDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text(words.t("Finish preparation?", "Завершить подготовку?", "Închei sesiunea de studiu?")) },
            text = { Text(words.t(
                "Your study time and progress will appear in the session results.",
                "Время занятий и прогресс будут доступны в итогах подготовки.",
                "Timpul de studiu și progresul vor apărea în rezultatele sesiunii.",
            )) },
            confirmButton = {
                LessonTextButton(
                    onClick = {
                        confirmFinish = false
                        vm.finish(active.startedAt)?.let { run ->
                            val chatId = smartTodayChatId(run.startedAt, run.position)
                            chatAi.cancelChatReply(chatId)
                            actionsAi.cancelChatReply(chatId)
                        }
                    },
                    modifier = Modifier.testTag("smart-today-confirm-finish"),
                    enabled = !state.working,
                ) { Text(words.t("Finish", "Завершить", "Încheie")) }
            },
            dismissButton = { LessonTextButton(onClick = { confirmFinish = false }) { Text(words.cancel) } },
        )
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LessonHeader(when {
                history -> words.smartHistory()
                reportRun != null -> words.t("Session results", "Итоги подготовки", "Rezultatele sesiunii")
                active?.awaitingNext == true -> words.t("Subject finished", "Предмет завершён", "Materia s-a încheiat")
                active?.timingStatus == SmartTimingStatus.PAUSED -> words.t("Break", "Перерыв", "Pauză")
                active != null -> words.t("Study session", "Подготовка", "Sesiune de studiu")
                else -> words.smartTitle()
            }, actions = {
                if (active != null && !history) {
                    LessonIconButton(
                        onClick = { addingSubject = true },
                        enabled = !state.working,
                        modifier = Modifier.testTag("smart-today-add-session-subject"),
                    ) { Icon(Icons.Outlined.Add, words.smartAddSubject()) }
                    LessonTextButton(
                        onClick = { confirmFinish = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("smart-today-finish"),
                        enabled = !state.working,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) { Text(words.t("Finish", "Завершить", "Încheie"), maxLines = 1) }
                }
            }) {
                LessonIconButton(onClick = ::back) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.t("Back", "Назад", "Înapoi"))
                }
            }
        },
        bottomBar = {
            if (!history && active == null && reportRun == null) SmartPlanSummary(editor, state.ready, state.freeMinutes, vm::start)
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            if (!history && !showTasks && active?.timingStatus == SmartTimingStatus.ACTIVE) {
                tutorState.SaveableStateProvider(smartTodayChatId(active.startedAt, active.position)) {
                    SmartTodaySessionChat(active, state, vm, onManageProvider, onOpenTextbook,
                        cloudAccess, { cloudAccess = it }, chatModelId, { chatModelId = it },
                        webResearch, { webResearch = it }) { showTasks = true }
                }
                return@Box
            }
            LazyColumn(
                Modifier.widthIn(max = 720.dp).fillMaxSize().testTag("smart-today-screen"),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (history) {
                    item { SmartMemorySettings(state, vm) }
                    active?.let { item {
                        SmartPanel {
                            SmartHeading(words.t("In progress", "В процессе", "În desfășurare"))
                            SmartDetail(it.step?.subjectName ?: it.step?.title.orEmpty())
                            LessonTextButton(onClick = { history = false }) { Text(words.smartResume()) }
                        }
                    } }
                    if (state.history.isEmpty()) item {
                        SmartPanel { SmartDetail(words.t("No sessions yet.", "Сессий пока нет.", "Nicio sesiune încă.")) }
                    }
                    items(state.history, key = { it.startedAt }) { run ->
                        SmartHistoryEntry(run, vm)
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
                        if (active.timingStatus == SmartTimingStatus.ACTIVE) item(key = "smart-exercise") {
                            LessonButton(onClick = { showTasks = false },
                                modifier = Modifier.fillMaxWidth().testTag("smart-today-open-tutor")) {
                                Text(words.t("Open tutor", "Открыть учебный чат", "Deschide conversația de studiu"))
                            }
                            SmartExercise(active, aiState, state.working || active.timingStatus != SmartTimingStatus.ACTIVE,
                                useRemote, { useRemote = it }, vm, ai, remote, onManageProvider)
                        }
                    } else if (reportRun != null) {
                        item(key = "smart-report") {
                            SmartPanel {
                                SmartSessionSummary(reportRun, vm::correctActiveTime)
                                reportRun.report?.let { report ->
                                    SmartHeading(words.t("AI review", "Разбор с ИИ", "Analiză AI"))
                                    SmartDetail(report.summary)
                                    report.recommendations.forEach { SmartDetail("• $it") }
                                }
                            }
                        }
                        item {
                            SmartProviderControls(aiState, useRemote, { useRemote = it }, onManageProvider) {
                                if (aiState.busy) SmartAiWorking(ai::cancel)
                                else LessonOutlinedButton(
                                    onClick = { vm.generateReport(ai, remote, reportRun.startedAt) },
                                    modifier = Modifier.fillMaxWidth().testTag("smart-today-generate-report"),
                                ) { Text(words.t("Get AI feedback", "Получить рекомендации ИИ", "Primește recomandări AI")) }
                            }
                            LessonButton(onClick = { reportSession = null }, modifier = Modifier.fillMaxWidth()) {
                                Text(words.t("Plan another session", "Составить новый план", "Pregătește o nouă sesiune"))
                            }
                        }
                    } else {
                        item(key = "smart-add-subject") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                LessonOutlinedButton(
                                    onClick = { addingSubject = true },
                                    enabled = state.ready,
                                    modifier = Modifier.fillMaxWidth().testTag("smart-today-add-subject"),
                                ) {
                                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                    Text(words.smartAddSubject(), Modifier.padding(start = 8.dp))
                                }
                                if (!state.ready) SmartDetail(words.t("Finding study material…",
                                    "Ищем учебные материалы…", "Se caută materiale de studiu…"))
                            }
                        }
                        smartTodayPlanRows(editor, state, planDraft) { planDraft = it }
                        if (state.plan != null || state.candidates.isNotEmpty() || aiState.busy) item(key = "smart-plan") {
                            SmartPlanRecommendations(state) {
                                if (state.candidates.isNotEmpty() || aiState.busy) SmartProviderControls(
                                    aiState, useRemote, { useRemote = it }, onManageProvider,
                                ) {
                                    if (aiState.busy) SmartAiWorking(ai::cancel)
                                    else LessonOutlinedButton(
                                        onClick = { vm.refresh(ai, remote, force = true) },
                                        modifier = Modifier.fillMaxWidth().testTag("smart-today-refresh-ai"),
                                        enabled = durationValid && state.ready && state.budget > 0,
                                    ) { Text(words.t("Generate with AI", "Составить с AI", "Generează cu AI")) }
                                }
                            }
                        }
                        item(key = "smart-options") {
                            SmartPanel {
                                LessonTextButton(
                                    onClick = { planOptions = !planOptions },
                                    modifier = Modifier.fillMaxWidth().testTag("smart-today-plan-options"),
                                ) {
                                    Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                                    Text(words.t("Recommendation settings", "Настройки рекомендаций", "Setările recomandărilor"),
                                        Modifier.weight(1f).padding(horizontal = 8.dp))
                                    Icon(if (planOptions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                                }
                                if (planOptions) SmartConfiguration(state, customTime, { customTime = it }, vm::setOptions)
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmartHeading(words.t("Suggested study time", "Время для рекомендуемого плана", "Timp de studiu sugerat"))
        state.freeMinutes?.let { free ->
            SmartDetail(words.t(
                "${words.smartMinutes(free)} until the next class",
                "${words.smartMinutes(free)} до следующего урока",
                "${words.smartMinutes(free)} până la următoarea lecție",
            ))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            smartDurations.forEach { minutes ->
                LessonFilterChip(
                    selected = !custom && options.minutes == minutes,
                    onClick = { onCustomTime(null); onOptions(options.copy(minutes = minutes)) },
                    enabled = state.ready,
                    label = { Text(words.smartMinutes(minutes)) },
                )
            }
            LessonFilterChip(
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
        SmartHeading(words.t("Focus recommendations", "Подбирать по предмету", "Alege disciplina recomandată"))
        SmartSubjectChoice(options.subjectId, state.subjects, state.ready) { onOptions(options.copy(subjectId = it)) }
        SmartHeading(words.t("Study pace", "Темп занятий", "Ritm de studiu"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LessonFilterChip(
                selected = !options.light,
                enabled = state.ready,
                onClick = { onOptions(options.copy(light = false)) },
                label = { Text(words.t("Normal", "Обычный", "Normal")) },
            )
            LessonFilterChip(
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
        LessonDropdownMenu(menu, onDismissRequest = { menu = false }) {
            LessonDropdownMenuItem(text = { Text(any) }, onClick = { menu = false; onSubject(null) })
            subjects.forEach { subject ->
                LessonDropdownMenuItem(text = { Text(subject.name) }, onClick = { menu = false; onSubject(subject.id) })
            }
        }
    }
}

@Composable
private fun SmartPlanRecommendations(state: SmartTodayState, content: @Composable () -> Unit) {
    val words = LocalWords.current
    val plan = state.plan
    SmartPanel {
        SmartHeading(words.t("Recommendations", "Рекомендации к плану", "Recomandări pentru plan"))
        plan?.let {
            SmartDetail(if (it.isAi) words.t("Suggested by AI", "Предложено ИИ", "Sugerat de AI")
                else words.t("Suggested on this device", "Предложено на устройстве", "Sugerat pe acest dispozitiv"))
        }
        plan?.reason?.takeIf(String::isNotBlank)?.let { SmartDetail(it) }
        content()
    }
}

@Composable
private fun SmartActiveStep(run: SmartRun, state: SmartTodayState, vm: SmartTodayViewModel) {
    val words = LocalWords.current
    val step = run.plan.steps.getOrNull(run.position)
    val candidate = step?.let { target -> state.catalog.firstOrNull { it.id == target.targetId } }
    val active = run.timingStatus == SmartTimingStatus.ACTIVE
    val endingBreak = run.plannedBreak && run.timing?.open != null
    var adjustPlan by rememberSaveable(run.startedAt, run.position) { mutableStateOf(false) }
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
        if (!run.awaitingNext) SmartSessionTimer(run)
        if (!active && step != null) {
            LessonButton(
                onClick = if (endingBreak) vm::endBreak else vm::resume,
                enabled = !state.working,
                modifier = Modifier.fillMaxWidth().testTag("smart-today-resume"),
            ) {
                Text(when {
                    endingBreak -> words.t("End break", "Закончить перерыв", "Încheie pauza")
                    run.awaitingNext -> words.t("Next subject", "Перейти к предмету", "Materia următoare")
                    else -> words.smartResume()
                })
            }
        }
        if (run.awaitingNext) {
            SmartHeading(words.t("Subject finished", "Предмет закончен", "Materia s-a încheiat"))
            run.plan.steps.getOrNull(run.position - 1)?.let { SmartDetail(it.subjectName ?: it.title.orEmpty()) }
            val next = step?.subjectName ?: step?.title.orEmpty()
            if (next.isNotBlank()) SmartDetail(words.t("Next: $next", "Дальше: $next", "Urmează: $next"))
        } else if (run.plannedBreak) {
            SmartHeading(words.t("Scheduled break", "Перерыв по плану", "Pauză planificată"))
        } else if (candidate != null) {
            SmartHeading(if (candidate.card == null) candidate.title else words.smartActivity(candidate.kind))
            if (step.goal.isNotBlank()) SmartDetail(step.goal)
            key(run.startedAt, run.position) {
                SmartStepInteraction(candidate, vm, enabled = active && !state.working)
            }
        } else if (step?.kind == SmartKind.MANUAL || run.events.any {
                it.kind == SmartEventKind.HOMEWORK_COMPLETED && it.objectId == step?.assignmentId()
            }) {
            SmartHeading(step?.title.orEmpty())
            step?.detail?.let { SmartDetail(it) }
            LessonButton(
                onClick = { vm.submit() }, modifier = Modifier.fillMaxWidth().testTag("smart-today-step-done"),
                enabled = active && !state.working,
            ) { Text(words.t("Complete step", "Завершить шаг", "Finalizează pasul")) }
        } else {
            step?.title?.let { SmartHeading(it) }
            SmartDetail(words.smartUnavailable())
        }
        run.outcomes.lastOrNull()?.let { outcome ->
            val previous = run.plan.steps.getOrNull(run.position - 1)
            val title = previous?.title ?: state.candidates.firstOrNull { it.id == previous?.targetId }?.title
            Text(
                listOfNotNull(title, words.smartOutcome(outcome)).joinToString(" · "),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val later = run.plan.steps.drop(run.position + 1).mapNotNull { it.subjectName }.distinct()
        if (later.isNotEmpty()) SmartDetail(words.t(
            "Later: ${later.joinToString(", ")}", "Дальше: ${later.joinToString(", ")}",
            "Mai târziu: ${later.joinToString(", ")}",
        ), maxLines = 2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active) LessonOutlinedButton(
                onClick = vm::pause,
                enabled = !state.working && step != null,
                modifier = Modifier.testTag("smart-today-pause"),
            ) {
                Text(words.t("Take a break", "Сделать перерыв", "Ia o pauză"))
            }
            LessonTextButton({ adjustPlan = true }, enabled = !state.working && step != null) {
                Text(words.t("Change planned time", "Изменить время в плане", "Schimbă timpul planificat"))
            }
            LessonTextButton(vm::skip, enabled = (active || endingBreak) && !state.working && step != null, modifier = Modifier.testTag("smart-today-skip")) {
                Text(words.t("Skip step", "Пропустить шаг", "Sari peste pas"))
            }
        }
    }
    if (adjustPlan && step != null) SmartMinutesDialog(
        title = words.t("Planned time for this step", "Время для этого шага", "Timp planificat pentru acest pas"),
        initialValue = step.plannedMinutes.toString(),
        range = 1..SmartTodayRules.MAX_STEP_MINUTES,
        onDismiss = { adjustPlan = false },
        onSave = { vm.adjustPlannedMinutes(run.startedAt, run.position, it); adjustPlan = false },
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
                Text(words.t("Next step without marking complete", "Дальше без отметки о выполнении",
                    "Pasul următor fără a marca tema"))
            }
        }
        else -> {
            (block?.content as? AiBlockContent.Visual)?.let { VisualLessonCard(it.scene) }
            (block?.content as? AiBlockContent.Text)?.let { content ->
                LessonMarkdown(content.text)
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
                        enabled = !working,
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
            LessonFilterChip(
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
                                LessonRadioButton(choice == index, onClick = null, enabled = enabled)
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
            LessonDropdownMenu(expanded = opened == index, onDismissRequest = { opened = -1 }) {
                choices.forEach { right ->
                    LessonDropdownMenuItem(text = { Text(right) }, onClick = {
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
private fun SmartHistoryEntry(run: SmartRun, vm: SmartTodayViewModel) {
    val words = LocalWords.current
    val formattedDate = remember(run.startedAt, words.language) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(words.locale)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(run.startedAt))
    }
    var expanded by rememberSaveable(run.startedAt) { mutableStateOf(false) }
    SmartPanel {
        SmartHeading(formattedDate)
        val facts = remember(run) { run.facts() }
        SmartDetail(words.t("${facts.subjectCount} subjects", "Предметов: ${facts.subjectCount}", "Materii: ${facts.subjectCount}") +
            (facts.activeMillis?.let { " · " + words.smartElapsed(it) } ?: ""))
        LessonTextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) words.t("Hide report", "Скрыть отчёт", "Ascunde raportul")
                else words.t("View report", "Открыть отчёт", "Vezi raportul"))
        }
        if (expanded) {
            SmartSessionSummary(run, vm::correctActiveTime)
            run.report?.let { report ->
                SmartDetail(report.summary)
                report.recommendations.forEach { SmartDetail(it) }
            }
            SmartHistoryActions(run, vm)
        }
    }
}

@Composable
private fun SmartSessionSummary(run: SmartRun, onCorrectTime: (Long, Int, Int) -> Unit) {
    val words = LocalWords.current
    val total = run.plan.steps.size
    val timing = run.timing
    var details by rememberSaveable(run.startedAt) { mutableStateOf(false) }
    var editStep by rememberSaveable(run.startedAt) { mutableStateOf<Int?>(null) }
    SmartSessionFactsPanel(run)
    LessonTextButton(
        onClick = { details = !details },
        modifier = Modifier.testTag("smart-today-report-details"),
    ) {
        Text(if (details) words.t("Hide step details", "Скрыть подробности шагов", "Ascunde detaliile pașilor")
        else words.t("Show step details", "Показать подробности шагов", "Arată detaliile pașilor"))
    }
    if (details) run.plan.steps.forEachIndexed { index, step ->
        val outcome = run.outcomes.getOrNull(index)
        val trackable = timing != null && index in timing.firstTrackedStepIndex..run.position
        val title = step.title ?: words.smartStepPosition(index + 1, total)
        Text(title, style = MaterialTheme.typography.titleSmall)
        val actual = timing?.takeIf { trackable }?.let { words.smartElapsed(it.activeMillis(index)) }
        SmartDetail(listOfNotNull(
            words.smartPlannedTime(step.minutes, step.plannedMinutes),
            actual?.let { words.t("Recorded $it", "Учтено $it", "Înregistrat $it") },
            outcome?.let(words::smartOutcome),
        ).joinToString(" · "))
        if (trackable) LessonTextButton({ editStep = index }, modifier = Modifier.testTag("smart-today-correct-time-$index")) {
            Text(words.t("Correct active time", "Исправить активное время", "Corectează timpul activ"))
        }
    }
    editStep?.let { index ->
        SmartMinutesDialog(
            title = words.t("Actual active time for this step", "Фактическое активное время шага", "Timpul activ real pentru acest pas"),
            initialValue = "",
            range = 0..9_999,
            onDismiss = { editStep = null },
            onSave = { onCorrectTime(run.startedAt, index, it); editStep = null },
        )
    }
    if (run.extraOutcomes.isNotEmpty()) SmartDetail(
        words.t("AI exercises", "Упражнения AI", "Exerciții AI") + " · " +
            run.extraOutcomes.joinToString(" · ") { words.smartOutcome(it) },
    )
}

@Composable
internal fun SmartMinutesDialog(title: String, initialValue: String, range: IntRange, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val words = LocalWords.current
    var value by rememberSaveable { mutableStateOf(initialValue) }
    val minutes = value.toIntOrNull()?.takeIf { it in range }
    LessonDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LessonTextField(
                value, { value = it.filter(Char::isDigit).take(range.last.toString().length) },
                modifier = Modifier.fillMaxWidth().testTag("smart-today-edit-minutes"),
                label = { Text(words.t("Minutes", "Минуты", "Minute")) },
                isError = value.isNotEmpty() && minutes == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
            )
        },
        confirmButton = {
            LessonTextButton(
                onClick = { minutes?.let(onSave) },
                enabled = minutes != null,
                modifier = Modifier.testTag("smart-today-save-minutes"),
            ) { Text(words.save) }
        },
        dismissButton = { LessonTextButton(onDismiss) { Text(words.cancel) } },
    )
}

@Composable
internal fun SmartPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun SmartHeading(value: String) {
    Text(value, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun SmartDetail(value: String, maxLines: Int = Int.MAX_VALUE) {
    Text(
        value,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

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
internal fun SmartSessionTimer(run: SmartRun, compact: Boolean = false) {
    val words = LocalWords.current
    val reducedMotion = LocalLessonReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val timing = run.timing
    val kind = if (run.plannedBreak) SmartIntervalKind.BREAK else SmartIntervalKind.ACTIVE
    val interval = timing?.open?.takeIf { it.stepIndex == run.position && it.kind == kind }
    val planned = (run.step?.plannedMinutes ?: 0) * 60_000L
    val closedMillis = remember(timing?.intervals, timing?.correctionsMillis, run.position, kind) {
        if (kind == SmartIntervalKind.ACTIVE) timing?.activeMillis(run.position) ?: 0L
        else timing?.intervals.orEmpty().filter { it.stepIndex == run.position && it.kind == kind }
            .sumOf(SmartTimeInterval::durationMillis)
    }
    val elapsed by produceState(SystemClock.elapsedRealtime(), interval?.started, reducedMotion, lifecycle, planned, closedMillis) {
        if (interval != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = SystemClock.elapsedRealtime()
                val remaining = planned - closedMillis - interval.elapsedMillis(value)
                val minuteBoundary = (remaining % 60_000L).takeIf { it > 0 } ?: 60_000L
                delay(if (reducedMotion && remaining > 0) minuteBoundary
                    else if (reducedMotion) 60_000L else 1_000L)
            }
        }
    }
    val openMillis = interval?.elapsedMillis(elapsed) ?: 0L
    val step = run.plan.steps.getOrNull(run.position)
    if (step != null && !compact) {
        SmartDetail(words.smartPlannedTime(step.minutes, step.plannedMinutes))
        if (timing != null && !run.plannedBreak) {
            val actual = words.smartElapsed(closedMillis + openMillis, reducedMotion)
            SmartDetail(words.t("Active time $actual", "Активное время $actual", "Timp activ $actual"))
        }
    }
    val status = when {
        run.timingStatus == SmartTimingStatus.ACTIVE || run.plannedBreak && interval != null -> {
            val remaining = (planned - closedMillis - openMillis + 999L) / 1_000L
            if (remaining > 0) words.smartRemaining(remaining, reducedMotion)
            else words.t(
                "Planned time reached.",
                "Время по плану вышло.",
                "Timpul planificat a expirat.",
            )
        }
        run.timingStatus == SmartTimingStatus.PAUSED -> words.t("On a break", "Перерыв", "Pauză")
        run.timingStatus == SmartTimingStatus.INTERRUPTED -> words.t(
            "Timing was interrupted. Resume to record new study time.",
            "Отсчёт прервался. Возобнови сессию, чтобы учесть дальнейшее время.",
            "Cronometrul a fost întrerupt. Reia sesiunea pentru a înregistra timpul de studiu.",
        )
        else -> null
    }
    status?.let {
        if (planned <= closedMillis + openMillis && interval != null) Text(it,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        else SmartDetail(it)
    }
}

private fun Words.smartTitle() = t("Smart Today", "Умный план на сегодня", "Plan inteligent pentru azi")
private fun Words.smartHistory() = t("Session history", "История занятий", "Istoricul sesiunilor")
private fun Words.smartResume() = t("Resume session", "Продолжить сессию", "Reia sesiunea")
private fun Words.smartHide() = t("Hide from Today", "Скрыть с экрана «Сегодня»", "Ascunde din Astăzi")
private fun Words.smartPostpone() = t("Postpone", "Отложить", "Amână")
private fun Words.smartUnavailable() = t("Study material unavailable", "Материал недоступен", "Material indisponibil")
internal fun Words.smartMinutes(minutes: Int) = t("$minutes min", "$minutes мин", "$minutes min")
internal fun Words.smartPlannedTime(original: Int, adjusted: Int): String {
    val originalTime = smartMinutes(original)
    val adjustedTime = smartMinutes(adjusted)
    return if (original == adjusted) t("Planned $originalTime", "По плану $originalTime", "Planificat $originalTime")
    else t(
        "Planned $originalTime · Adjusted $adjustedTime",
        "По плану $originalTime · После изменения $adjustedTime",
        "Planificat $originalTime · Ajustat $adjustedTime",
    )
}

internal fun Words.smartElapsed(millis: Long, minutesOnly: Boolean = false): String {
    val totalSeconds = millis / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return if (minutesOnly) t("$minutes min", "$minutes мин", "$minutes min")
    else t("$minutes min $seconds sec", "$minutes мин $seconds сек", "$minutes min $seconds sec")
}
private fun Words.smartStepPosition(index: Int, count: Int) = t("Step $index of $count", "Шаг $index из $count", "Pasul $index din $count")

internal fun Words.smartActivity(kind: SmartKind): String = when (kind) {
    SmartKind.HOMEWORK -> t("Homework", "Домашнее задание", "Temă")
    SmartKind.EXAM -> t("Test preparation", "Подготовка к контрольной", "Pregătire pentru test")
    SmartKind.CARDS -> t("Review a card", "Повторение карточки", "Repetă o fișă")
    SmartKind.MISTAKES -> t("Review a mistake", "Работа над ошибкой", "Revizuiește o greșeală")
    SmartKind.PRACTICE -> t("Practice", "Тренировка", "Exersare")
    SmartKind.EXPLAIN -> t("Read an explanation", "Чтение объяснения", "Citește o explicație")
    SmartKind.MANUAL -> t("Manual task", "Своё задание", "Sarcină adăugată manual")
    SmartKind.BREAK -> t("Break", "Перерыв", "Pauză")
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
    "INVALID_REPORT" -> t("AI feedback was unavailable. The session results are saved.", "Рекомендации ИИ недоступны. Итоги сессии сохранены.", "Recomandările AI nu sunt disponibile. Rezultatele sunt salvate.")
    "STORAGE" -> t("Could not save the session. Try again.", "Не удалось сохранить сессию. Попробуй ещё раз.", "Sesiunea nu a putut fi salvată. Încearcă din nou.")
    "NO_EXERCISE" -> t("Could not generate an exercise for this step.", "Не удалось создать упражнение для этого шага.", "Exercițiul pentru acest pas nu a putut fi generat.")
    "INVALID_ANSWER" -> t("Check your answer and try again.", "Проверь ответ и попробуй ещё раз.", "Verifică răspunsul și încearcă din nou.")
    else -> t("Smart Today could not complete this action.", "Не удалось выполнить это действие.", "Acțiunea nu a putut fi finalizată.")
}

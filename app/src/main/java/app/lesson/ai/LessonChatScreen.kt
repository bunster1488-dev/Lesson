package app.lesson.ai

import app.lesson.ui.LessonTextField
import androidx.activity.compose.BackHandler
import app.lesson.visual.VisualLessonCard
import app.lesson.visual.VisualLibraryButton
import app.lesson.visual.VisualSpec
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

private data class ChatModelChoice(val id: String, val label: String, val remote: Boolean, val profile: String? = null)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LessonChatScreen(
    onManageProvider: () -> Unit,
    onStudyPack: (() -> Unit)? = null,
    initialPrompt: String? = null,
    initialChatId: String? = null,
    onSolveMath: ((String, String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val w = LocalWords.current
    val reducedMotion = LocalLessonReducedMotion.current
    val store = remember(context) { LessonChatStore(context) }
    val chats by store.chats.collectAsStateWithLifecycle(emptyList())
    val vm: AiViewModel = viewModel(key = "lesson-standalone-chat")
    val model by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(initialChatId ?: initialPrompt?.let { UUID.randomUUID().toString() }) }
    var activeTurn by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var storageError by remember { mutableStateOf(false) }
    var selectedModel by rememberSaveable { mutableStateOf<String?>(null) }
    var modelMenuOpen by remember { mutableStateOf(false) }
    val defaultRemote = remember(context) { RemoteAiConfigStore.loadPublic(context) }
    val named = remember(context) { RemoteAiConfigStore.namedProviders(context) }
    val choices = buildList {
        if (model.modelName.isNotBlank()) add(ChatModelChoice("local", model.modelName, false))
        if (model.remoteEnabled && defaultRemote != null) add(ChatModelChoice("cloud", defaultRemote.model, true))
        named.forEach { profile -> add(ChatModelChoice("named:${profile.name}", "${profile.name} · ${profile.model}", true, profile.name)) }
    }
    val choice = choices.firstOrNull { it.id == selectedModel } ?: choices.firstOrNull()

    LaunchedEffect(Unit) { vm.refreshChatProvider() }
    BackHandler(enabled = selected != null && initialPrompt == null) { selected = null }

    val chatId = selected
    if (chatId == null) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                LessonButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { selected = UUID.randomUUID().toString() },
                ) { Text(w.t("New chat", "Новый чат", "Chat nou")) }
            }
            item { VisualLibraryButton() }
            if (onStudyPack != null) item {
                LessonOutlinedButton(onClick = onStudyPack, modifier = Modifier.fillMaxWidth()) {
                    Text(w.t("Study Pack", "Учебный набор", "Pachet de studiu"))
                }
            }
            if (onSolveMath != null) item {
                LessonOutlinedButton(onClick = { onSolveMath("", null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(w.t("Solve with LessCalc", "Решить в LessCalc", "Rezolvă în LessCalc"))
                }
            }
            items(chats, key = { it.id }) { chat ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    ListItem(
                        modifier = Modifier.clickable { selected = chat.id },
                        headlineContent = { Text(chat.title, maxLines = 2) },
                        supportingContent = {
                            Text(chat.turns.lastOrNull()?.answer.orEmpty(), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            }
        }
        return
    }

    val conversation = chats.firstOrNull { it.id == chatId }
    val turns = conversation?.turns.orEmpty()
    val studyContext = conversation?.context ?: AiStudyContext()
    var draft by rememberSaveable(chatId) { mutableStateOf(initialPrompt.orEmpty()) }
    var requestVisual by rememberSaveable(chatId) { mutableStateOf(false) }
    var attachedScene by rememberSaveable(chatId) { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    var remoteConsent by remember(chatId, choice?.id) { mutableStateOf(false) }
    var historyConsent by remember(chatId, choice?.id) { mutableStateOf(false) }
    val allowRemote = choice?.remote == true && remoteConsent
    val canSend = choice != null && (!choice.remote || allowRemote) && !model.busy && !saving
    val currentTurn = activeTurn
    val isCurrentChatBusy = model.busy && turns.any { it.id == currentTurn }
    val previousSolid = turns.lastOrNull { it.visual?.kind?.solid == true }?.visual
    val canUseLocalAction = !model.busy && !saving
    fun localSection(question: String, scene: VisualSpec?) =
        if (asksToShowSection(question) && referencesSection(question)) scene?.withSection() else null
    fun send(turn: ChatTurn, isNew: Boolean) {
        val section = localSection(turn.question, turn.visualContext)
        if (!canSend && (!canUseLocalAction || section == null)) return
        saving = true
        storageError = false
        val history = if (allowRemote && !historyConsent) emptyList() else turns.filter { it.id != turn.id }
        scope.launch {
            try {
                store.saveTurn(chatId, turn.copy(context = studyContext))
                if (isNew) { draft = ""; requestVisual = false; attachedScene = null }
                if (section != null) {
                    activeTurn = null
                    store.answer(chatId, turn.id, w.t("Horizontal section of the previous solid.",
                        "Горизонтальное сечение предыдущего тела.", "Secțiunea orizontală a corpului anterior."), section)
                    return@launch
                }
                activeTurn = turn.id
                val mode = if (turn.visualRequest) AiMode.VISUAL_GENERATION else AiMode.TUTOR
                val visualContext = turn.visualContext
                val question = if (visualContext == null) turn.question else
                    turn.question.take(3400) + "\nSelected scene data: " + visualContext.reference()
                vm.generate(
                    question, gpu = false, allowRemote = allowRemote,
                    chatHistory = if (mode == AiMode.VISUAL_GENERATION && !allowRemote) {
                        history.takeLast(1).map { it.copy(question = it.question.take(120), answer = it.answer.take(160)) }
                    } else history,
                    chatRemoteProfile = choice?.profile, requireRemote = choice?.remote == true,
                    context = studyContext, mode = mode,
                    saveStructured = if (mode == AiMode.VISUAL_GENERATION) { result ->
                        val visual = result.blocks.mapNotNull { (it.content as? AiBlockContent.Visual)?.scene }.singleOrNull()
                        val answer = result.blocks.mapNotNull { (it.content as? AiBlockContent.Text)?.text }
                            .joinToString("\n\n").ifBlank { when (w.language) {
                                "ru" -> "Интерактивная визуализация"
                                "ro" -> "Vizualizare interactivă"
                                else -> "Interactive visualization"
                            } }
                        store.answer(chatId, turn.id, answer, visual)
                    } else null,
                ) { answer ->
                    store.answer(chatId, turn.id, answer)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                storageError = true
            } finally {
                saving = false
            }
        }
    }

    LaunchedEffect(chatId, turns.size, isCurrentChatBusy, reducedMotion) {
        if (turns.isNotEmpty()) {
            if (reducedMotion) list.scrollToItem(turns.lastIndex)
            else list.animateScrollToItem(turns.lastIndex)
        }
    }

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var chatMenuOpen by remember(chatId) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (initialPrompt == null) LessonTextButton(onClick = { selected = null }) {
                Text(w.t("All chats", "Все чаты", "Toate chat-urile"))
            }
            Spacer(Modifier.weight(1f))
            if (!keyboardVisible) AiContextButton(vm, studyContext, draft.ifBlank { turns.lastOrNull()?.question.orEmpty() },
                enabled = !model.busy && !saving, compact = true) { updated ->
                saving = true
                storageError = false
                scope.launch {
                    try { store.setContext(chatId, updated) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { storageError = true }
                    finally { saving = false }
                }
            }
            Box {
                IconButton(onClick = { chatMenuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, w.t("Chat options", "Действия в чате", "Opțiuni de chat"))
                }
                DropdownMenu(chatMenuOpen, onDismissRequest = { chatMenuOpen = false }) {
                    if (onStudyPack != null) DropdownMenuItem(
                        text = { Text(w.t("Study Pack", "Учебный набор", "Pachet de studiu")) },
                        onClick = { chatMenuOpen = false; onStudyPack() },
                    )
                    if (onSolveMath != null) DropdownMenuItem(
                        text = { Text(w.t("Solve in LessCalc", "Решить в LessCalc", "Rezolvă în LessCalc")) },
                        onClick = {
                            chatMenuOpen = false
                            onSolveMath(draft.ifBlank { turns.lastOrNull()?.question.orEmpty() }, chatId)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(w.t("AI settings", "Настройки ИИ", "Setări AI")) },
                        onClick = { chatMenuOpen = false; onManageProvider() },
                    )
                }
            }
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (turns.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null,
                            modifier = Modifier.padding(16.dp).size(26.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(w.t("Start with a question", "Начни с вопроса", "Începe cu o întrebare"),
                        style = MaterialTheme.typography.titleMedium)
                }
            }
            items(turns, key = { it.id }) { turn ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        modifier = Modifier.align(Alignment.End).widthIn(max = 360.dp),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) { SelectionContainer { Text(turn.question, Modifier.padding(12.dp)) } }
                    if (turn.context.sources.isNotEmpty()) {
                        Text(
                            w.t("Selected sources: ", "Выбранные источники: ", "Surse selectate: ") +
                                turn.context.sources.joinToString { ref -> ref.title + (ref.page?.let { " (PDF ${it.filePage})" } ?: "") },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val pending = turn.id == activeTurn
                    val answer = turn.answer.ifBlank { if (pending && model.busy) model.answer else "" }
                    if (answer.isNotBlank()) {
                        if (turn.visual == null) AiVisualizationParser.parse(answer)?.let { AiAnswerVisualization(it) }
                        SelectionContainer { Text(answer, Modifier.padding(horizontal = 4.dp)) }
                        turn.visual?.let { scene ->
                            VisualLessonCard(scene, onAsk = { followUp ->
                                draft = followUp.substringBefore('\n')
                                attachedScene = followUp.substringAfter('\n', "")
                            })
                        }
                    } else if (pending && model.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (turn.answer.isBlank() && !(pending && model.busy)) {
                        LessonTextButton(enabled = canSend || (canUseLocalAction && localSection(turn.question, turn.visualContext) != null),
                            onClick = { send(turn, isNew = false) }) {
                            Text(w.t("Retry", "Повторить", "Încearcă din nou"))
                        }
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(10.dp)) {
                if (!keyboardVisible) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.weight(1f)) {
                            LessonTextButton(enabled = !model.busy, onClick = {
                                if (choices.isEmpty()) onManageProvider() else modelMenuOpen = true
                            }) {
                                Text(choice?.label ?: w.t("Choose a model", "Выбрать модель", "Alege un model"),
                                    modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false },
                                modifier = Modifier.widthIn(max = 320.dp)) {
                                choices.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                        onClick = { selectedModel = option.id; modelMenuOpen = false },
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text(w.t("Manage models", "Управление моделями", "Gestionează modelele")) },
                                    onClick = { modelMenuOpen = false; onManageProvider() })
                            }
                        }
                        FilterChip(requestVisual, { requestVisual = !requestVisual }, enabled = !model.busy,
                            label = { Text(w.t("Visualize", "Визуализация", "Vizualizează"), maxLines = 1) })
                    }
                    if (choice?.remote == true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = remoteConsent, onCheckedChange = { remoteConsent = it }, enabled = !model.busy)
                            Text(w.t("Send this message and selected context to this provider", "Отправлять сообщение и выбранный контекст этому провайдеру",
                                "Trimite mesajul și contextul selectat acestui furnizor"), style = MaterialTheme.typography.bodySmall)
                        }
                        if (remoteConsent && turns.any { it.answer.isNotBlank() }) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = historyConsent, onCheckedChange = { historyConsent = it }, enabled = !model.busy)
                            Text(w.t("Also send up to three recent exchanges", "Также отправлять до трёх последних обменов",
                                "Trimite și ultimele trei schimburi de mesaje"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (storageError || (model.problem != null && turns.any { it.id == activeTurn })) {
                    val invalidScene = model.errorDetail == "INVALID_STRUCTURED_RESULT" &&
                        turns.any { it.id == activeTurn && it.visualRequest }
                    val message = if (invalidScene) w.t(
                        "The model returned an invalid scene. Retry or select another model.",
                        "Модель вернула некорректную сцену. Повтори запрос или выбери другую модель.",
                        "Modelul a returnat o scenă nevalidă. Încearcă din nou sau alege alt model.",
                    ) else w.t("Couldn't save or get a reply. Retry the message.",
                        "Не удалось сохранить или получить ответ. Повтори запрос.",
                        "Nu s-a putut salva sau primi răspunsul. Încearcă din nou.")
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
                if (!keyboardVisible && attachedScene != null) FilterChip(true, { attachedScene = null },
                    label = { Text(w.t("Scene attached", "Сцена приложена", "Scenă atașată")) })

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LessonTextField(
                        value = draft, onValueChange = { draft = it.take(4000) },
                        modifier = Modifier.weight(1f), maxLines = if (keyboardVisible) 3 else 4,
                        label = { Text(w.t("Message", "Сообщение", "Mesaj")) },
                    )
                    if (isCurrentChatBusy) {
                        LessonTextButton(onClick = vm::cancel) { Text(w.t("Stop", "Стоп", "Oprește")) }
                    } else LessonButton(enabled = draft.isNotBlank() &&
                        (canSend || (canUseLocalAction && localSection(draft, previousSolid) != null)), onClick = {
                        val visual = requestVisual || isVisualQuestion(draft)
                        val selectedScene = attachedScene?.let { runCatching { VisualSpec.parse(org.json.JSONObject(it)) }.getOrNull() }
                        val prior = previousSolid?.takeIf { visual && referencesSection(draft) }
                        val visualContext = selectedScene?.takeIf { !asksToShowSection(draft) || it.kind.solid } ?: prior
                        send(ChatTurn(UUID.randomUUID().toString(), draft.trim(), visualRequest = visual,
                            visualContext = visualContext), isNew = true)
                    }) { Text(w.t("Send", "Отправить", "Trimite")) }
                }
            }
        }
    }
}


private val visualWords = Regex(
    "(?iu)визуализ|визуальн|(?:построй|нарисуй|изобрази|покажи).{0,45}(?:куб|пирами|график|треугольник|окружност|сечен|призм|параллелепипед|сфер|конус|цилиндр|отрезок|многоугольник|парабол|угол|точк|прямую)|" +
        "\\b(?:plot|visually|visuali[sz]e)\\b|(?:draw|build|show|render|sketch).{0,35}(?:cube|pyramid|graph|triangle|circle|section|prism|sphere|cone|cylinder|polygon|segment|point|angle|plane|parabola)|" +
        "vizual\\b|(?:deseneaz|construie|arată|vizualiz).{0,35}(?:cub|piramid|grafic|cerc|triunghi|secțiun|con|sfer|cilindr)"
)
private val sectionWords = Regex("(?iu)сечени|\\b(?:cross[- ]?)?section\\b|secțiun")
private val sectionCommand = Regex("(?iu)покажи|show|arată")
internal fun isVisualQuestion(question: String) = visualWords.containsMatchIn(question) || asksToShowSection(question)
private fun asksToShowSection(question: String) = isSectionQuestion(question) && sectionCommand.containsMatchIn(question)
private fun isSectionQuestion(question: String) = sectionWords.containsMatchIn(question)

private fun referencesSection(question: String) = isSectionQuestion(question) &&
    Regex("(?iu)его|её|этого|этой|\\Wits\\W|\\bof\\s+it\\b|\\Wacestui\\W|\\Wacestei\\W").containsMatchIn(" " + question + " ")

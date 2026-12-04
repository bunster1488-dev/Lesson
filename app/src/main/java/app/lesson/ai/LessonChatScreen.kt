package app.lesson.ai

import app.lesson.ui.LessonTextField
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.ChatBubbleOutline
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
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

private data class ChatModelChoice(val id: String, val label: String, val remote: Boolean, val profile: String? = null)

@Composable
internal fun LessonChatScreen(onManageProvider: () -> Unit) {
    val context = LocalContext.current
    val w = LocalWords.current
    val store = remember(context) { LessonChatStore(context) }
    val chats by store.chats.collectAsStateWithLifecycle(emptyList())
    val vm: AiViewModel = viewModel(key = "lesson-standalone-chat")
    val model by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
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
    BackHandler(enabled = selected != null) { selected = null }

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

    val turns = chats.firstOrNull { it.id == chatId }?.turns.orEmpty()
    var draft by rememberSaveable(chatId) { mutableStateOf("") }
    val list = rememberLazyListState()
    var remoteConsent by remember(chatId, choice?.id) { mutableStateOf(false) }
    val allowRemote = choice?.remote == true && remoteConsent
    val canSend = choice != null && (!choice.remote || allowRemote) && !model.busy && !saving
    val currentTurn = activeTurn
    val isCurrentChatBusy = model.busy && turns.any { it.id == currentTurn }
    fun send(turn: ChatTurn, isNew: Boolean) {
        if (!canSend) return
        saving = true
        storageError = false
        val history = turns.filter { it.id != turn.id }
        scope.launch {
            try {
                if (isNew) {
                    store.append(chatId, turn)
                    draft = ""
                }
                activeTurn = turn.id
                vm.generate(
                    turn.question, gpu = false, allowRemote = allowRemote, chatHistory = history,
                    chatRemoteProfile = choice?.profile, requireRemote = choice?.remote == true,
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

    LaunchedEffect(chatId, turns.size, isCurrentChatBusy) {
        if (turns.isNotEmpty()) list.animateScrollToItem(turns.lastIndex)
    }

    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LessonTextButton(onClick = { selected = null }) { Text(w.t("All chats", "Все чаты", "Toate chat-urile")) }
            LessonTextButton(onClick = onManageProvider) { Text(w.t("AI settings", "Настройки ИИ", "Setări AI")) }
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
                    val pending = turn.id == activeTurn
                    val answer = turn.answer.ifBlank { if (pending && model.busy) model.answer else "" }
                    if (answer.isNotBlank()) {
                        AiVisualizationParser.parse(answer)?.let { AiAnswerVisualization(it) }
                        SelectionContainer { Text(answer, Modifier.padding(horizontal = 4.dp)) }
                    } else if (pending && model.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (turn.answer.isBlank() && !(pending && model.busy)) {
                        LessonTextButton(enabled = canSend, onClick = { send(turn, isNew = false) }) {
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
                    Box {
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
                    if (choice?.remote == true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = remoteConsent, onCheckedChange = { remoteConsent = it }, enabled = !model.busy)
                            Text(w.t("Send messages and recent history to this provider", "Отправлять сообщения и недавнюю историю этому провайдеру",
                                "Trimite mesajele și istoricul recent acestui furnizor"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (storageError || (model.problem != null && turns.any { it.id == activeTurn })) {
                    Text(w.t("Couldn't save or get a reply. Retry the message.", "Не удалось сохранить или получить ответ. Повтори запрос.", "Nu s-a putut salva sau primi răspunsul. Încearcă din nou."),
                        color = MaterialTheme.colorScheme.error)
                }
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
                    } else LessonButton(enabled = canSend && draft.isNotBlank(), onClick = {
                        send(ChatTurn(UUID.randomUUID().toString(), draft.trim()), isNew = true)
                    }) { Text(w.t("Send", "Отправить", "Trimite")) }
                }
            }
        }
    }
}

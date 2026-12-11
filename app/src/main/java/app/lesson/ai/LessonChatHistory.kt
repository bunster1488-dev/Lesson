package app.lesson.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.lesson.ui.LessonDialog
import app.lesson.ui.LocalLessonPageActive
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonFilterChip
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalLessonReducedMotion
import app.lesson.ui.LocalWords
import app.lesson.ui.lessonHeadingMarker
import app.lesson.visual.VisualLibraryButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LessonChatHistory(
    chats: List<LessonChat>,
    activeId: String,
    store: LessonChatStore,
    onOpenChat: (String) -> Unit,
    onNewChat: () -> Unit,
    onClose: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    val w = LocalWords.current
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val reducedMotion = LocalLessonReducedMotion.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var fromBand by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameTitle by rememberSaveable { mutableStateOf("") }
    var renameError by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val active = chats.firstOrNull { it.id == activeId }
    val drawerVisible = drawer.currentValue == DrawerValue.Open || drawer.targetValue == DrawerValue.Open
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val setDrawer: (DrawerValue) -> Unit = { target ->
        focus.clearFocus()
        scope.launch {
            if (reducedMotion) drawer.snapTo(target)
            else if (target == DrawerValue.Open) drawer.open()
            else drawer.close()
        }
    }
    BackHandler(enabled = LocalLessonPageActive.current && (drawerVisible || onClose != null)) {
        if (drawerVisible) setDrawer(DrawerValue.Closed) else onClose?.invoke()
    }
    val startNew = {
        onNewChat()
        fromBand = false
        search = ""
        if (drawerVisible) setDrawer(DrawerValue.Closed) else focus.clearFocus()
    }
    val showTitle = w.t("AI Chat", "Чат с ИИ", "Chat cu AI")
    val historyTitle = w.t("Chat history", "История чатов", "Istoricul conversațiilor")
    val newTitle = w.t("New chat", "Новый чат", "Chat nou")
    val renameLabel = w.t("Rename chat", "Переименовать чат", "Redenumește conversația")
    val visibleChats = remember(chats, search, fromBand) {
        val query = search.trim()
        chats.filter { it.turns.isNotEmpty() && !it.fromSmartToday && it.fromWear == fromBand &&
            (query.isBlank() || it.title.contains(query, ignoreCase = true) ||
                it.turns.any { turn -> turn.question.contains(query, ignoreCase = true) }) }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = drawerVisible,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = .56f),
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.widthIn(max = 344.dp).fillMaxWidth(.88f),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                if (drawerVisible) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(historyTitle, Modifier.weight(1f).lessonHeadingMarker().semantics { heading() },
                            style = MaterialTheme.typography.titleLarge)
                        LessonIconButton(onClick = { setDrawer(DrawerValue.Closed) }) {
                            Icon(Icons.Outlined.Close, w.t("Close history", "Закрыть историю", "Închide istoricul"))
                        }
                    }
                    LessonButton(onClick = startNew, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(newTitle)
                    }
                    LessonTextField(
                        value = search, onValueChange = { search = it.take(100) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        label = { Text(w.t("Search chats", "Поиск по чатам", "Caută conversații")) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                    )
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LessonFilterChip(!fromBand, { fromBand = false },
                            label = { Text(w.t("Chats", "Чаты", "Conversații")) })
                        LessonFilterChip(fromBand, { fromBand = true },
                            label = { Text(w.t("From the band", "С браслета", "De pe brățară")) })
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (visibleChats.isEmpty()) item {
                            Text(if (search.isBlank()) w.t("No saved chats yet", "Сохранённых чатов пока нет", "Încă nu există conversații salvate")
                                else w.t("No matches", "Ничего не найдено", "Niciun rezultat"),
                                Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(visibleChats, key = { it.id }) { chat ->
                            val chosen = chat.id == activeId
                            val title = chat.title.ifBlank { newTitle }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = if (chosen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(
                                        Modifier.weight(1f).heightIn(min = 56.dp)
                                            .semantics { selected = chosen }
                                            .clickable {
                                                onOpenChat(chat.id)
                                                setDrawer(DrawerValue.Closed)
                                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        chat.turns.lastOrNull()?.let { turn ->
                                            val preview = turn.answer.ifBlank { turn.question }.trim()
                                                .lineSequence().firstOrNull().orEmpty().trimStart('#', ' ', '>', '*')
                                            if (preview.isNotBlank() && preview != title) Text(
                                                preview, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis, color = if (chosen)
                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .84f)
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    LessonIconButton(onClick = {
                                        renameId = chat.id
                                        renameTitle = title.take(72)
                                        renameError = false
                                    }) {
                                        Icon(Icons.Outlined.Edit, renameLabel, Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        if (!fromBand && search.isBlank()) item {
                            Box(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) { VisualLibraryButton() }
                        }
                    }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onClose != null) LessonIconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, w.t("Back", "Назад", "Înapoi"))
                }
                LessonIconButton(onClick = {
                    fromBand = active?.fromWear == true
                    setDrawer(DrawerValue.Open)
                }) {
                    Icon(Icons.Outlined.Menu, historyTitle)
                }
                Text(active?.title?.takeIf(String::isNotBlank) ?: showTitle,
                    Modifier.weight(1f).padding(horizontal = 5.dp).lessonHeadingMarker().semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LessonIconButton(onClick = startNew) { Icon(Icons.Outlined.Edit, newTitle) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                content()
                if (!drawerVisible) Box(
                    Modifier.align(Alignment.CenterStart).width(14.dp).fillMaxHeight()
                        .pointerInput(drawer, direction, reducedMotion) {
                            var total = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { total = 0f },
                                onDragEnd = { if (total * direction >= 38.dp.toPx()) setDrawer(DrawerValue.Open) },
                                onHorizontalDrag = { _, amount -> total += amount },
                            )
                        },
                )
            }
        }
    }

    renameId?.let { id ->
        LessonDialog(
            onDismissRequest = { if (!renaming) renameId = null },
            title = { Text(renameLabel) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LessonTextField(renameTitle, { renameTitle = it.take(72); renameError = false },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        enabled = !renaming, label = { Text(w.t("Name", "Название", "Nume")) })
                    if (renameError) Text(w.t("Couldn't rename the chat", "Не удалось переименовать чат",
                        "Conversația nu a putut fi redenumită"), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                LessonTextButton(enabled = !renaming && renameTitle.isNotBlank(), onClick = {
                    renaming = true
                    scope.launch {
                        try {
                            if (store.rename(id, renameTitle)) renameId = null else renameError = true
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            renameError = true
                        } finally {
                            renaming = false
                        }
                    }
                }) { Text(w.t("Save", "Сохранить", "Salvează")) }
            },
            dismissButton = {
                LessonTextButton(enabled = !renaming, onClick = { renameId = null }) {
                    Text(w.t("Cancel", "Отмена", "Anulează"))
                }
            },
        )
    }
}

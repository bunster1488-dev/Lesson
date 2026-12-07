package app.lesson.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ai.AiViewModel
import org.json.JSONObject

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeWidgetsScreen(
    value: List<String>,
    onChange: (List<String>) -> Unit,
    sizes: Map<String, Int> = emptyMap(),
    onSizeChange: (String, Int) -> Unit = { _, _ -> },
    customTitle: String = "",
    customBody: String = "",
    onCustomWidgetSave: (String, String) -> Unit = { _, _ -> },
    onOpenAiSettings: () -> Unit = {}
) {
    val w = LocalWords.current
    val aiVm: AiViewModel = viewModel()
    val aiState by aiVm.state.collectAsStateWithLifecycle()
    var widgetPrompt by rememberSaveable { mutableStateOf("") }
    var allowRemoteWidgetGeneration by rememberSaveable { mutableStateOf(false) }
    var createWidgetExpanded by rememberSaveable { mutableStateOf(false) }
    var waitingForWidget by remember { mutableStateOf(false) }
    var widgetGenerationMessage by remember { mutableStateOf<String?>(null) }
    val labels = mapOf(
        "clock" to w.t("Current time", "Текущее время", "Ora curentă"),
        "lesson" to w.t("Next lesson", "Следующий урок", "Următoarea lecție"),
        "schedule" to w.t("Today's timetable", "Расписание на сегодня", "Orarul de azi"),
        "assignments" to w.t("Homework", "Домашние задания", "Teme"),
        "exams" to w.t("Tests and preparation", "Контрольные", "Teste și pregătire"),
        "grades" to w.t("Grades", "Оценки", "Note"),
        "substitutions" to w.t("Substitutions", "Замены уроков", "Înlocuiri"),
        "quick_ai" to w.t("AI study helper", "Учебный AI-помощник", "Asistent AI"),
        "lesscards" to "LessCards",
        "notes" to w.t("Notes and textbooks", "Заметки и учебники", "Note și manuale"),
        "ai_custom" to w.t("AI-created widget", "Виджет от AI", "Widget creat cu AI")
    )
    var order by remember(value) { mutableStateOf(HomeWidgetIds.sanitize(value)) }
    val currentOrder by rememberUpdatedState(order)
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var showControls by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    LaunchedEffect(waitingForWidget, aiState.busy, aiState.answer) {
        if (waitingForWidget && !aiState.busy) {
            val generated = runCatching { JSONObject(aiState.answer).let { it.optString("title").trim() to it.optString("body").trim() } }.getOrNull()
            if (generated != null && generated.first.isNotBlank() && generated.second.isNotBlank()) {
                onCustomWidgetSave(generated.first.take(80), generated.second.take(500))
                val newOrder = (order + "ai_custom").distinct()
                order = newOrder
                onChange(newOrder)
                createWidgetExpanded = false
                widgetGenerationMessage = w.t("Widget added to Home.", "Виджет добавлен на главный экран.", "Widgetul a fost adăugat pe ecranul principal.")
            } else {
                widgetGenerationMessage = w.t("The model did not return a widget. Try a shorter request or check the AI settings.", "Модель не вернула виджет. Попробуй сократить запрос или проверить настройки AI.", "Modelul nu a creat widgetul. Încearcă o cerere mai scurtă sau verifică setările AI.")
            }
            waitingForWidget = false
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("home-widget-canvas"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item(key = "editor-header") {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(w.t("Move and size widgets", "Перемещай и меняй размер", "Mută și redimensionează"), style = MaterialTheme.typography.titleLarge)
                Text(w.t("Hold to move a widget. Tap its size to switch between S, M and L.", "Удерживай виджет, чтобы переместить. Нажми на размер, чтобы выбрать S, M или L.", "Ține apăsat pentru a muta widgetul. Atinge mărimea pentru S, M sau L."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        item(key = "widget-add-toggle") {
            OutlinedButton(onClick = { showControls = !showControls }, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                Icon(if (showControls) Icons.Outlined.Close else Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (showControls) w.t("Close widget list", "Закрыть список виджетов", "Închide lista") else w.t("Add a widget", "Добавить виджет", "Adaugă un widget"))
            }
        }

        item(key = "ai-widget-generator") {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .90f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.lessonTopRim(MaterialTheme.colorScheme.onSurface, 24f),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(w.t("Create a Home widget", "Сделать виджет для главной", "Creează un widget pentru Acasă"), style = MaterialTheme.typography.titleMedium)
                    if (!createWidgetExpanded) {
                        LessonOutlinedButton(onClick = { createWidgetExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(w.t("Describe a widget", "Описать виджет", "Descrie un widget"))
                        }
                    } else {
                        Text(w.t("Describe what you want to see. Lesson uses the local model, or a remote provider only with your consent.", "Опиши, что должно быть на главной. Lesson использует локальную модель, а удалённую — только после твоего согласия.", "Descrie ce vrei să vezi. Lesson folosește modelul local sau un furnizor la distanță doar cu acordul tău."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LessonTextField(widgetPrompt, { widgetPrompt = it }, Modifier.fillMaxWidth(), label = { Text(w.t("For example: a weekly study plan", "Например: план подготовки на неделю", "De exemplu: plan de studiu săptămânal")) }, minLines = 2, maxLines = 4)
                        if (aiState.remoteEnabled) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(allowRemoteWidgetGeneration, { allowRemoteWidgetGeneration = it })
                            Text(w.t("Allow sending this request to my API provider", "Разрешить отправить этот запрос моему API-провайдеру", "Permite trimiterea cererii către furnizorul meu API"), style = MaterialTheme.typography.bodySmall)
                        }
                        if (aiState.modelBytes == 0L && !aiState.remoteEnabled) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(w.t("Connect an API or install a local model to generate widgets.", "Подключи API или установи локальную модель для генерации.", "Conectează un API sau instalează un model local pentru generare."), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LessonTextButton(onClick = onOpenAiSettings) { Text(w.t("AI settings", "Настройки AI", "Setări AI")) }
                        }
                        widgetGenerationMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                        LessonButton(
                            enabled = widgetPrompt.isNotBlank() && !aiState.busy && (aiState.modelBytes > 0 || allowRemoteWidgetGeneration && aiState.remoteEnabled),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                waitingForWidget = true
                                widgetGenerationMessage = null
                                aiVm.generate(
                                    prompt = "Create a concise, useful school-planner Home widget from this request: ${widgetPrompt.trim().take(500)}. Return only valid JSON with string fields title (max 50 characters) and body (max 280 characters). Do not invent school data; write a helpful reusable summary or checklist.",
                                    gpu = false,
                                    allowRemote = allowRemoteWidgetGeneration
                                )
                            }
                        ) { Text(if (aiState.busy && waitingForWidget) w.t("Creating…", "Создаю…", "Se creează…") else w.t("Generate widget", "Создать виджет", "Generează widget")) }
                    }
                    if (customTitle.isNotBlank()) Text(w.t("Current widget", "Текущий виджет", "Widget curent") + " · $customTitle", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (showControls) {
            items(HomeWidgetIds.all.filterNot { it in order }, key = { "available-$it" }) { id ->
                OutlinedButton(
                    onClick = { order = order + id; onChange(order) },
                    modifier = Modifier.fillMaxWidth().testTag("home-widget-add-$id")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(labels[id].orEmpty(), Modifier.weight(1f))
                }
            }
        }

        items(order, key = { it }) { id ->
            val size = HomeWidgetSize.sanitize(sizes[id] ?: HomeWidgetSize.STANDARD)
            val isDragging = draggedId == id
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(if (isDragging) 2.dp else 1.dp, if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
                    .animateItem(
                        fadeInSpec = tween(130),
                        placementSpec = tween(240, easing = FastOutSlowInEasing),
                        fadeOutSpec = tween(100)
                    )
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffset else 0f
                        scaleX = if (isDragging) 1.035f else 1f
                        scaleY = if (isDragging) 1.035f else 1f
                        rotationZ = 0f
                        shadowElevation = if (isDragging) 20.dp.toPx() else 0f
                    }
                    .lessonTopRim(MaterialTheme.colorScheme.onSurface, 24f)
                    .pointerInput(id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggedId = id
                                dragOffset = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDragEnd = { draggedId = null; dragOffset = 0f },
                            onDragCancel = { draggedId = null; dragOffset = 0f }
                        ) { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            val current = currentOrder
                            val index = current.indexOf(id)
                            val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                            if (index >= 0 && itemInfo != null && amount.y != 0f) {
                                val direction = if (amount.y > 0f) 1 else -1
                                val neighborId = current.getOrNull(index + direction)
                                val neighbor = neighborId?.let { key -> listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } }
                                val center = itemInfo.offset + dragOffset + itemInfo.size / 2f
                                val neighborCenter = neighbor?.let { it.offset + it.size / 2f }
                                val crossed = neighborCenter != null &&
                                    (if (direction > 0) center >= neighborCenter else center <= neighborCenter)
                                if (crossed) {
                                    val rowShift = (neighbor.offset - itemInfo.offset).toFloat()
                                    order = current.toMutableList().apply { add(index + direction, removeAt(index)) }
                                    onChange(order)
                                    dragOffset -= rowShift
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                val pointerY = itemInfo.offset + change.position.y
                                val layout = listState.layoutInfo
                                val edge = 54.dp.toPx()
                                if (pointerY < layout.viewportStartOffset + edge && index > 0) {
                                    listState.dispatchRawDelta(-18.dp.toPx())
                                } else if (pointerY > layout.viewportEndOffset - edge && index < current.lastIndex) {
                                    listState.dispatchRawDelta(18.dp.toPx())
                                }
                            }
                        }
                    }
                    .testTag("home-widget-card-$id")
            ) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.DragHandle, contentDescription = null, tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(labels[id].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        TextButton(
                            onClick = { onSizeChange(id, (size + 1) % 3) },
                            modifier = Modifier.testTag("home-widget-size-$id").semantics {
                                contentDescription = w.t("Widget size", "Размер виджета", "Dimensiune widget")
                                stateDescription = when (size) {
                                    HomeWidgetSize.COMPACT -> w.t("Compact", "Компактный", "Compact")
                                    HomeWidgetSize.EXPANDED -> w.t("Expanded", "Большой", "Extins")
                                    else -> w.t("Standard", "Обычный", "Standard")
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                        ) {
                            Text(listOf("S", "M", "L")[size])
                        }
                        IconButton(onClick = {
                            if (order.size > 1) {
                                order = order - id
                                onChange(order)
                            }
                        }, enabled = order.size > 1, modifier = Modifier.size(34.dp).testTag("home-widget-remove-$id")) {
                            Icon(Icons.Outlined.Close, contentDescription = w.t("Remove widget", "Убрать виджет", "Elimină widgetul"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    WidgetPreview(id = id, size = size, customTitle = customTitle, customBody = customBody)
                }
            }
        }

        item(key = "widget-bottom-space") { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun WidgetPreview(id: String, size: Int, customTitle: String = "", customBody: String = "") {
    val w = LocalWords.current
    val rows = when (size) {
        HomeWidgetSize.COMPACT -> 1
        HomeWidgetSize.EXPANDED -> 3
        else -> 2
    }
    val previews = when (id) {
        "clock" -> listOf("08:30", "Понедельник", "Следующий урок · Химия")
        "lesson" -> listOf("09:15   Биология", "00:18:42 до конца", "Далее · Математика")
        "schedule" -> listOf("09:15  Биология", "10:05  Математика", "11:00  История")
        "assignments" -> listOf("• Прочитать § 12", "• Задачи 4–7", "• Подготовка к теме")
        "exams" -> listOf("Контрольная · Пятница", "Физика · повторение", "Готово · 3 из 8 тем")
        "grades" -> listOf("Математика     5", "Биология        4", "Средний балл  4,6")
        "substitutions" -> listOf("Урок 3 · кабинет 24", "Урок 5 · отменён", "После 6-го · домой")
        "quick_ai" -> listOf("Задать вопрос по уроку", "Учебник подключён", "Продолжить занятие")
        "lesscards" -> listOf("Повторить сегодня · 12", "Серия · 6 дней", "Следующее · 4 минуты")
        "ai_custom" -> listOf(customTitle.ifBlank { "Ваш учебный виджет" }, customBody.ifBlank { "Содержимое появится после генерации" }, "AI Engine")
        else -> listOf("Учебник по биологии", "Страница 84 · конспект", "Продолжить чтение")
    }
    val visible = previews.take(rows)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.76f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = when (size) {
                HomeWidgetSize.COMPACT -> 74.dp
                HomeWidgetSize.EXPANDED -> 132.dp
                else -> 98.dp
            }).padding(horizontal = 13.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            visible.forEachIndexed { index, text ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (id == "schedule") Text(text.take(5), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else if (id == "lesscards") repeat(3) { dot ->
                        Box(Modifier.size(5.dp).background(if (dot == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small))
                    }
                    Text(text, style = if (index == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        color = if (index == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, modifier = Modifier.weight(1f))
                }
            }
            if (id == "lesson" && size != HomeWidgetSize.COMPACT) {
                LinearProgressIndicator(progress = { 0.62f }, modifier = Modifier.fillMaxWidth().height(3.dp))
            }
            if (size == HomeWidgetSize.EXPANDED) {
                Text(w.t("Touch layout preview", "Предпросмотр виджета", "Previzualizare widget"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

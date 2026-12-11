package app.lesson.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Style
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
import androidx.compose.ui.text.style.TextOverflow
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
    val colors = MaterialTheme.colorScheme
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
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Icon(Icons.Outlined.DragHandle, contentDescription = null, tint = colors.onSurfaceVariant)
                Text(w.t("Hold to move a widget. Tap its size to switch between S, M and L.", "Удерживай виджет, чтобы переместить. Нажми на размер, чтобы выбрать S, M или L.", "Ține apăsat pentru a muta widgetul. Atinge mărimea pentru S, M sau L."),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }

        item(key = "widget-add-toggle") {
            LessonButton(onClick = { showControls = !showControls }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(if (showControls) Icons.Outlined.Close else Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (showControls) w.t("Close widget list", "Закрыть список виджетов", "Închide lista") else w.t("Add a widget", "Добавить виджет", "Adaugă un widget"))
            }
        }

        if (showControls) {
            items(HomeWidgetIds.all.filterNot { it in order }, key = { "available-$it" }) { id ->
                LessonOutlinedButton(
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
                shape = lessonTabShape(20.dp),
                color = if (isDragging) colors.surfaceContainerHigh else colors.surfaceContainer,
                border = if (isDragging) BorderStroke(2.dp, colors.primary) else null,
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
                        Text(labels[id].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        LessonTextButton(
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
                        LessonIconButton(onClick = {
                            if (order.size > 1) {
                                order = order - id
                                onChange(order)
                            }
                        }, enabled = order.size > 1, modifier = Modifier.size(48.dp).testTag("home-widget-remove-$id")) {
                            Icon(Icons.Outlined.Close, contentDescription = w.t("Remove widget", "Убрать виджет", "Elimină widgetul"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    WidgetPreview(id = id, size = size, customTitle = customTitle, customBody = customBody)
                }
            }
        }

        item(key = "ai-widget-generator") {
            Surface(
                shape = lessonTabShape(20.dp),
                color = colors.surfaceContainer,
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = colors.primary, modifier = Modifier.size(19.dp))
                        Text(w.t("Create a Home widget", "Сделать виджет для главной", "Creează un widget pentru Acasă"),
                            style = MaterialTheme.typography.titleSmall)
                    }
                    if (!createWidgetExpanded) {
                        LessonOutlinedButton(onClick = { createWidgetExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(w.t("Describe a widget", "Описать виджет", "Descrie un widget"))
                        }
                    } else {
                        Text(w.t("Describe what you want to see. Lesson uses the local model, or a remote provider only with your consent.", "Опиши, что должно быть на главной. Lesson использует локальную модель, а удалённую — только после твоего согласия.", "Descrie ce vrei să vezi. Lesson folosește modelul local sau un furnizor la distanță doar cu acordul tău."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LessonTextField(widgetPrompt, { widgetPrompt = it }, Modifier.fillMaxWidth(), label = { Text(w.t("For example: a weekly study plan", "Например: план подготовки на неделю", "De exemplu: plan de studiu săptămânal")) }, minLines = 2, maxLines = 4)
                        if (aiState.remoteEnabled) Row(verticalAlignment = Alignment.CenterVertically) {
                            LessonCheckbox(allowRemoteWidgetGeneration, { allowRemoteWidgetGeneration = it })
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

        item(key = "widget-bottom-space") { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun WidgetPreview(id: String, size: Int, customTitle: String = "", customBody: String = "") {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val rows = when (size) {
        HomeWidgetSize.COMPACT -> 1
        HomeWidgetSize.EXPANDED -> 3
        else -> 2
    }
    val previews = when (id) {
        "clock" -> listOf("08:30", w.t("Monday", "Понедельник", "Luni"),
            w.t("Next class · Chemistry", "Следующий урок · Химия", "Următoarea lecție · Chimie"))
        "lesson" -> listOf(w.t("09:15 · Biology", "09:15 · Биология", "09:15 · Biologie"),
            w.t("18 min left", "Осталось 18 минут", "Au rămas 18 minute"),
            w.t("Next · Mathematics", "Далее · Математика", "Urmează · Matematică"))
        "schedule" -> listOf(w.t("09:15 Biology", "09:15 Биология", "09:15 Biologie"),
            w.t("10:05 Mathematics", "10:05 Математика", "10:05 Matematică"),
            w.t("11:00 History", "11:00 История", "11:00 Istorie"))
        "assignments" -> listOf(w.t("Read § 12", "Прочитать § 12", "Citește § 12"),
            w.t("Exercises 4–7", "Задачи 4–7", "Exercițiile 4–7"),
            w.t("Prepare for the topic", "Подготовка к теме", "Pregătire pentru temă"))
        "exams" -> listOf(w.t("Test · Friday", "Контрольная · Пятница", "Test · Vineri"),
            w.t("Physics · review", "Физика · повторение", "Fizică · recapitulare"),
            w.t("Open the review plan", "Открыть план подготовки", "Deschide planul de recapitulare"))
        "grades" -> listOf(w.t("Mathematics · 5", "Математика · 5", "Matematică · 5"),
            w.t("Biology · 4", "Биология · 4", "Biologie · 4"),
            w.t("Average grade · 4.6", "Средний балл · 4,6", "Media · 4,6"))
        "substitutions" -> listOf(w.t("Lesson 3 · room 24", "Урок 3 · кабинет 24", "Lecția 3 · sala 24"),
            w.t("Lesson 5 · cancelled", "Урок 5 · отменён", "Lecția 5 · anulată"))
        "quick_ai" -> listOf(w.t("Ask about a lesson", "Задать вопрос по уроку", "Pune o întrebare despre lecție"),
            w.t("Textbook linked", "Учебник подключён", "Manual conectat"),
            w.t("Continue studying", "Продолжить занятие", "Continuă studiul"))
        "lesscards" -> listOf(w.t("Review today", "Повторить сегодня", "Repetă azi"),
            w.t("Review a deck", "Открыть колоду", "Deschide un pachet"))
        "ai_custom" -> listOf(customTitle.ifBlank { w.t("Your study widget", "Твой учебный виджет", "Widgetul tău de studiu") },
            customBody.ifBlank { w.t("Generate content to see it here", "Здесь появится результат генерации", "Generează conținut pentru a-l vedea aici") })
        else -> listOf(w.t("Biology textbook", "Учебник по биологии", "Manual de biologie"),
            w.t("Page 84 · notes", "Страница 84 · конспект", "Pagina 84 · notițe"),
            w.t("Continue reading", "Продолжить чтение", "Continuă lectura"))
    }
    val visible = previews.take(rows)
    Surface(
        shape = lessonTabShape(13.dp),
        color = colors.surfaceContainerLow,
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
                    if (id == "schedule") {
                        Text(text.take(5), style = MaterialTheme.typography.labelMedium, color = colors.primary,
                            modifier = Modifier.widthIn(min = 44.dp))
                    } else if (index == 0) {
                        val symbol = when (id) {
                            "clock", "lesson" -> Icons.Outlined.Schedule
                            "substitutions" -> Icons.Outlined.CalendarMonth
                            "assignments", "notes" -> Icons.Outlined.Description
                            "exams" -> Icons.Outlined.FactCheck
                            "grades" -> Icons.Outlined.Insights
                            "lesscards" -> Icons.Outlined.Style
                            else -> Icons.Outlined.AutoAwesome
                        }
                        Icon(symbol, contentDescription = null, tint = colors.primary, modifier = Modifier.size(19.dp))
                    }
                    Text(if (id == "schedule") text.drop(5).trimStart() else text,
                        style = if (id == "clock" && index == 0) MaterialTheme.typography.titleMedium
                            else if (index == 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        color = if (index == 0) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            if (id == "lesson" && size != HomeWidgetSize.COMPACT) {
                LinearProgressIndicator(progress = { 0.62f }, modifier = Modifier.fillMaxWidth().height(3.dp))
            }
        }
    }
}

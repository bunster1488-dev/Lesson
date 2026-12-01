package app.lesson.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeWidgetsScreen(
    value: List<String>,
    onChange: (List<String>) -> Unit,
    sizes: Map<String, Int> = emptyMap(),
    onSizeChange: (String, Int) -> Unit = { _, _ -> }
) {
    val w = LocalWords.current
    val labels = mapOf(
        "lesson" to w.t("Next lesson", "Следующий урок", "Următoarea lecție"),
        "schedule" to w.t("Today's timetable", "Расписание на сегодня", "Orarul de azi"),
        "assignments" to w.t("Homework", "Домашние задания", "Teme"),
        "exams" to w.t("Tests and preparation", "Контрольные", "Teste și pregătire"),
        "grades" to w.t("Grades", "Оценки", "Note"),
        "substitutions" to w.t("Substitutions", "Замены уроков", "Înlocuiri"),
        "quick_ai" to w.t("AI study helper", "Учебный AI-помощник", "Asistent AI"),
        "lesscards" to "LessCards",
        "notes" to w.t("Notes and textbooks", "Заметки и учебники", "Note și manuale")
    )
    var order by remember(value) { mutableStateOf(HomeWidgetIds.sanitize(value)) }
    val currentOrder by rememberUpdatedState(order)
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var showControls by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val wobble by rememberInfiniteTransition(label = "home-widget-edit-wobble").animateFloat(
        initialValue = -0.35f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(210), RepeatMode.Reverse),
        label = "home-widget-wobble"
    )

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("home-widget-canvas"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item(key = "editor-header") {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(w.t("Arrange your Home screen", "Настрой главный экран", "Configurează ecranul principal"), style = MaterialTheme.typography.headlineSmall)
                Text(w.t("This is your layout. Hold a widget to drag it; tap its size to switch between S, M and L.", "Это макет главной. Удерживай виджет и перетаскивай; нажми на размер, чтобы выбрать S, M или L.", "Acesta este aranjamentul tău. Ține un widget ca să-l muți; atinge mărimea pentru S, M sau L."), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        items(order, key = { it }) { id ->
            val size = HomeWidgetSize.sanitize(sizes[id] ?: HomeWidgetSize.STANDARD)
            val isDragging = draggedId == id
            val tilt = if (isDragging) 0f else wobble
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(if (isDragging) 2.dp else 1.dp, if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
                    .animateItem(
                        fadeInSpec = tween(130),
                        placementSpec = spring(dampingRatio = 0.74f, stiffness = 360f),
                        fadeOutSpec = tween(100)
                    )
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffset else 0f
                        scaleX = if (isDragging) 1.035f else 1f
                        scaleY = if (isDragging) 1.035f else 1f
                        rotationZ = tilt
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
                                if (crossed && neighbor != null) {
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
                        TextButton(onClick = { onSizeChange(id, (size + 1) % 3) }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                            Text(listOf("S", "M", "L")[size], modifier = Modifier.testTag("home-widget-size-$id"))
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
                    WidgetPreview(id = id, size = size)
                }
            }
        }

        item(key = "widget-add-toggle") {
            OutlinedButton(onClick = { showControls = !showControls }, modifier = Modifier.fillMaxWidth()) {
                Icon(if (showControls) Icons.Outlined.Remove else Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (showControls) w.t("Done adding widgets", "Готово", "Gata") else w.t("Add a widget", "Добавить виджет", "Adaugă un widget"))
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
        item(key = "widget-bottom-space") { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun WidgetPreview(id: String, size: Int) {
    val w = LocalWords.current
    val rows = when (size) {
        HomeWidgetSize.COMPACT -> 1
        HomeWidgetSize.EXPANDED -> 3
        else -> 2
    }
    val previews = when (id) {
        "lesson" -> listOf("09:15   Биология", "00:18:42 до конца", "Далее · Математика")
        "schedule" -> listOf("09:15  Биология", "10:05  Математика", "11:00  История")
        "assignments" -> listOf("• Прочитать § 12", "• Задачи 4–7", "• Подготовка к теме")
        "exams" -> listOf("Контрольная · Пятница", "Физика · повторение", "Готово · 3 из 8 тем")
        "grades" -> listOf("Математика     5", "Биология        4", "Средний балл  4,6")
        "substitutions" -> listOf("Урок 3 · кабинет 24", "Урок 5 · отменён", "После 6-го · домой")
        "quick_ai" -> listOf("Задать вопрос по уроку", "Учебник подключён", "Продолжить занятие")
        "lesscards" -> listOf("Повторить сегодня · 12", "Серия · 6 дней", "Следующее · 4 минуты")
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

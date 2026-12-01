package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import kotlin.math.abs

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
        "lesson" to w.t("Current lesson", "Текущий урок", "Lecția curentă"),
        "schedule" to w.t("Today's timetable", "Расписание на сегодня", "Orarul de azi"),
        "assignments" to w.t("Homework", "Домашние задания", "Teme"),
        "exams" to w.t("Tests and preparation", "Контрольные и подготовка", "Teste și pregătire"),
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
    var dragRemainder by remember { mutableFloatStateOf(0f) }
    var showControls by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(w.t("Home screen widgets", "Виджеты главного экрана", "Widgeturi pe ecranul principal"), style = MaterialTheme.typography.headlineSmall)
                Text(w.t("Hold a card and drag it to move. Change its size on the card.", "Удерживай карточку и перетаскивай. Размер меняй прямо на ней.", "Ține apăsat un card și trage-l. Schimbă dimensiunea direct pe card."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(w.t("Your home preview", "Предпросмотр главной", "Previzualizare ecran principal"), style = MaterialTheme.typography.titleMedium)
            }
        }

        items(order, key = { it }) { id ->
            val size = HomeWidgetSize.sanitize(sizes[id] ?: HomeWidgetSize.STANDARD)
            val isDragging = draggedId == id
            val scale by animateFloatAsState(if (isDragging) 1.025f else 1f, spring(dampingRatio = 0.72f, stiffness = 500f), label = "widget-drag-scale-$id")
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(if (isDragging) 1.5.dp else 1.dp, if (isDragging) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffset else 0f
                        scaleX = scale
                        scaleY = scale
                        shadowElevation = if (isDragging) 22.dp.toPx() else 0f
                    }
                    .pointerInput(id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggedId = id
                                dragOffset = 0f
                                dragRemainder = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDragEnd = {
                                draggedId = null
                                dragOffset = 0f
                                dragRemainder = 0f
                            },
                            onDragCancel = {
                                draggedId = null
                                dragOffset = 0f
                                dragRemainder = 0f
                            }
                        ) { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            dragRemainder += amount.y
                            val threshold = 68.dp.toPx()
                            while (abs(dragRemainder) >= threshold) {
                                val current = currentOrder
                                val index = current.indexOf(id)
                                val step = if (dragRemainder > 0f) 1 else -1
                                val target = (index + step).coerceIn(0, current.lastIndex)
                                if (index < 0 || target == index) {
                                    dragRemainder = 0f
                                    dragOffset = 0f
                                    break
                                }
                                order = current.toMutableList().apply { add(target, removeAt(index)) }
                                onChange(order)
                                dragRemainder -= step * threshold
                                dragOffset = dragRemainder
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                    .testTag("home-widget-card-$id")
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = when (size) {
                        HomeWidgetSize.COMPACT -> 106.dp
                        HomeWidgetSize.EXPANDED -> 188.dp
                        else -> 142.dp
                    }).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(labels[id].orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                            Text(w.t("Live on Today", "Обновляется на главной", "Actualizat pe Azi"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.DragHandle, contentDescription = w.t("Hold and drag to reorder", "Удерживай и перетаскивай", "Ține și trage pentru reordonare"), tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            HomeWidgetSize.COMPACT to w.t("S", "S", "S"),
                            HomeWidgetSize.STANDARD to w.t("M", "M", "M"),
                            HomeWidgetSize.EXPANDED to w.t("L", "L", "L")
                        ).forEach { (option, label) ->
                            FilterChip(selected = size == option, onClick = { onSizeChange(id, option) }, label = { Text(label) })
                        }
                    }
                }
            }
        }

        item(key = "widget-controls-toggle") {
            LessonOutlinedButton(onClick = { showControls = !showControls }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showControls) w.t("Hide widget controls", "Скрыть управление", "Ascunde controalele") else w.t("Add or hide widgets", "Добавить или скрыть виджеты", "Adaugă sau ascunde widgeturi"))
            }
        }

        if (showControls) {
            items(HomeWidgetIds.all.filterNot { it in order }, key = { "disabled-$it" }) { id ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(labels[id].orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Switch(checked = false, onCheckedChange = { enabled ->
                            if (enabled) {
                                order = order + id
                                onChange(order)
                            }
                        })
                    }
                }
            }
            items(order, key = { "enabled-$it" }) { id ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(labels[id].orEmpty(), Modifier.weight(1f))
                        Switch(checked = true, onCheckedChange = { enabled ->
                            if (!enabled && order.size > 1) {
                                order = order - id
                                onChange(order)
                            }
                        })
                    }
                }
            }
        }
        item(key = "bottom-space") { Spacer(Modifier.height(24.dp)) }
    }
}

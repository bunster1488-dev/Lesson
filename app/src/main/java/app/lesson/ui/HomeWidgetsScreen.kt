package app.lesson.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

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
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var showControls by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(w.t("Home screen widgets", "Виджеты главного экрана", "Widgeturi pe ecranul principal"), style = MaterialTheme.typography.headlineSmall)
        Text(w.t("Touch and hold a preview card to move it. Change its size right on the card.", "Зажми карточку предпросмотра и перетащи. Размер меняй прямо на карточке.", "Ține apăsat cardul de previzualizare pentru a-l muta. Schimbă dimensiunea chiar pe card."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(w.t("Your home preview", "Предпросмотр главной", "Previzualizare ecran principal"), style = MaterialTheme.typography.titleMedium)
        order.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                row.forEach { id ->
                    val index = order.indexOf(id)
                    val size = HomeWidgetSize.sanitize(sizes[id] ?: HomeWidgetSize.STANDARD)
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f).height(when (size) { HomeWidgetSize.COMPACT -> 116.dp; HomeWidgetSize.EXPANDED -> 190.dp; else -> 148.dp })
                            .pointerInput(order, index) {
                                detectDragGesturesAfterLongPress(onDragStart = { dragDistance = 0f; dragX = 0f }, onDragEnd = {
                                    val step = when { dragDistance > 42.dp.toPx() -> 2; dragDistance < -42.dp.toPx() -> -2; dragX > 42.dp.toPx() -> 1; dragX < -42.dp.toPx() -> -1; else -> 0 }
                                    val target = (index + step).coerceIn(0, order.lastIndex)
                                    if (step != 0 && target != index) { order = order.toMutableList().apply { add(target, removeAt(index)) }; onChange(order) }
                                    dragDistance = 0f; dragX = 0f
                                }) { change, amount -> change.consume(); dragDistance += amount.y; dragX += amount.x }
                            }
                    ) {
                        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(labels[id].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                                Icon(Icons.Outlined.DragHandle, contentDescription = w.t("Hold and drag", "Зажми и перетащи", "Ține și trage"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                listOf(HomeWidgetSize.COMPACT, HomeWidgetSize.STANDARD, HomeWidgetSize.EXPANDED).forEach { option ->
                                    FilterChip(selected = size == option, onClick = { onSizeChange(id, option) }, label = { Text(when (option) { HomeWidgetSize.COMPACT -> w.t("S", "S", "S"); HomeWidgetSize.EXPANDED -> w.t("L", "L", "L"); else -> w.t("M", "M", "M") }) })
                                }
                            }
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        LessonOutlinedButton(onClick = { showControls = !showControls }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showControls) w.t("Hide widget controls", "Скрыть управление", "Ascunde controalele") else w.t("More widget controls", "Другие настройки виджетов", "Mai multe setări pentru widgeturi"))
        }
        if (showControls) {
        order.forEachIndexed { index, id ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(Icons.Outlined.DragHandle, contentDescription = w.t("Hold and drag to reorder", "Удерживайте и перетаскивайте", "Ține apăsat și trage"), modifier = Modifier.pointerInput(order, index) {
                            detectDragGesturesAfterLongPress(onDragStart = { dragDistance = 0f }, onDragEnd = { dragDistance = 0f }) { change, amount ->
                                change.consume(); dragDistance += amount.y
                                val threshold = 56.dp.toPx()
                                if (dragDistance > threshold && index < order.lastIndex) {
                                    order = order.toMutableList().apply { add(index + 1, removeAt(index)) }; onChange(order); dragDistance = 0f
                                } else if (dragDistance < -threshold && index > 0) {
                                    order = order.toMutableList().apply { add(index - 1, removeAt(index)) }; onChange(order); dragDistance = 0f
                                }
                            }
                        }.padding(8.dp))
                        Text(labels[id].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = true, onCheckedChange = { enabled ->
                            order = order.toMutableList().apply { if (!enabled) remove(id) }
                            onChange(order)
                        })
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            HomeWidgetSize.COMPACT to w.t("Compact", "Компактный", "Compact"),
                            HomeWidgetSize.STANDARD to w.t("Standard", "Обычный", "Standard"),
                            HomeWidgetSize.EXPANDED to w.t("Expanded", "Большой", "Extins")
                        ).forEach { (size, label) ->
                            FilterChip(
                                selected = HomeWidgetSize.sanitize(sizes[id] ?: HomeWidgetSize.STANDARD) == size,
                                onClick = { onSizeChange(id, size) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }
        HomeWidgetIds.all.filterNot { it in order }.forEach { id ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(labels[id].orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Switch(checked = false, onCheckedChange = { enabled -> if (enabled) { order = order + id; onChange(order) } })
                }
            }
        }
        }
        Spacer(Modifier.height(36.dp))
    }
}

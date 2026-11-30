package app.lesson.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

@Composable
fun HomeWidgetsScreen(value: List<String>, onChange: (List<String>) -> Unit) {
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(w.t("Home screen widgets", "Виджеты главного экрана", "Widgeturi pe ecranul principal"), style = MaterialTheme.typography.headlineSmall)
        Text(w.t("Hold the handle and drag to reorder. Switch a widget off to remove it from Home.", "Удерживайте значок и перетаскивайте блоки. Выключите переключатель, чтобы убрать виджет с главного экрана.", "Ține apăsat mânerul și trage pentru reordonare. Dezactivează pentru a scoate widgetul de pe ecran."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        order.forEachIndexed { index, id ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Icon(Icons.Outlined.DragHandle, contentDescription = w.t("Drag to reorder", "Перетащить", "Trage pentru reordonare"), modifier = Modifier.pointerInput(order, index) {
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
        Spacer(Modifier.height(36.dp))
    }
}

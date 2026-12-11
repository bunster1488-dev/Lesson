package app.lesson.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HolidayCalendar(today: LocalDate, initialRange: LongRange? = null, onRemove: (() -> Unit)? = null, onDismiss: () -> Unit, onSave: (Long, Long) -> Unit) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    var monthOffset by rememberSaveable { mutableIntStateOf(initialRange?.let { java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(LocalDate.ofEpochDay(it.first))).toInt() } ?: 0) }
    var start by rememberSaveable { mutableStateOf(initialRange?.first) }
    var end by rememberSaveable { mutableStateOf(initialRange?.last) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    val month = YearMonth.from(today).plusMonths(monthOffset.toLong())
    val dateFormat = remember(w.locale) { DateTimeFormatter.ofPattern("d MMM yyyy", w.locale) }
    val monthLabel = month.atDay(1).format(DateTimeFormatter.ofPattern("LLLL yyyy", w.locale))
        .replaceFirstChar { it.titlecase(w.locale) }
    val length = start?.let { a -> end?.let { b -> b - a + 1 } }
    val valid = length != null && length in 1L..366L
    fun label(day: Long?) = day?.let { LocalDate.ofEpochDay(it).format(dateFormat) }
        ?: w.t("Select date", "Выбрать дату", "Alege data")
    fun choose(day: Long) {
        val from = start
        if (!pickingEnd || from == null) {
            start = day
            if (end?.let { it < day } == true) end = null
            pickingEnd = true
        } else {
            start = minOf(from, day)
            end = maxOf(from, day)
            pickingEnd = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(w.t("School holidays", "Каникулы", "Vacanță școlară"), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (pickingEnd && start != null) w.t("Tap the last day of your holidays.", "Нажми на последний день каникул.", "Atinge ultima zi de vacanță.")
                else if (valid) w.t("Tap either date to change it.", "Чтобы изменить период, выбери «С» или «По».", "Atinge o dată pentru a o schimba.")
                else w.t("Tap the first day, then the last day.", "Нажми на первый день каникул, затем на последний.", "Atinge prima zi, apoi ultima."),
                color = colors.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LessonFilterChip(selected = !pickingEnd, onClick = { pickingEnd = false }, modifier = Modifier.weight(1f),
                    label = { Text(w.t("From", "С", "De la") + "  " + label(start)) })
                LessonFilterChip(selected = pickingEnd, onClick = { pickingEnd = true }, enabled = start != null,
                    modifier = Modifier.weight(1f), label = { Text(w.t("To", "По", "Până la") + "  " + label(end)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LessonIconButton(onClick = { monthOffset-- }) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, w.t("Previous month", "Предыдущий месяц", "Luna anterioară"))
                }
                Text(monthLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                LessonIconButton(onClick = { monthOffset++ }) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, w.t("Next month", "Следующий месяц", "Luna următoare"))
                }
            }
            Row {
                DayOfWeek.entries.forEach { day ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(day.getDisplayName(TextStyle.SHORT, w.locale), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            val leading = month.atDay(1).dayOfWeek.value - 1
            repeat((leading + month.lengthOfMonth() + 6) / 7) { week ->
                Row {
                    repeat(7) { weekday ->
                        val number = week * 7 + weekday - leading + 1
                        if (number !in 1..month.lengthOfMonth()) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            val date = month.atDay(number)
                            val day = date.toEpochDay()
                            val first = start
                            val last = end
                            val endpoint = day == first || day == last
                            val between = first != null && last != null && day in first..last
                            val fill = when {
                                endpoint -> colors.primary
                                between -> colors.secondaryContainer
                                else -> colors.surface
                            }
                            val ink = when {
                                endpoint -> colors.onPrimary
                                between -> colors.onSecondaryContainer
                                date == today -> colors.primary
                                else -> colors.onSurface
                            }
                            Surface(
                                onClick = { choose(day) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                                    contentDescription = date.format(dateFormat)
                                    selected = endpoint || between
                                },
                                shape = if (endpoint) CircleShape else MaterialTheme.shapes.extraSmall,
                                color = fill,
                                contentColor = ink,
                            ) { Box(contentAlignment = Alignment.Center) { Text(number.toString()) } }
                        }
                    }
                }
            }
            if (length != null) Text(
                if (valid) w.t("The first and last days are included.", "Первый и последний дни входят в каникулы.", "Prima și ultima zi sunt incluse.")
                else w.t("Select up to 366 days.", "Выбери не больше 366 дней.", "Alege cel mult 366 de zile."),
                color = if (valid) colors.onSurfaceVariant else colors.error,
                style = MaterialTheme.typography.bodySmall,
            )
            if (onRemove != null) {
                var confirmRemove by rememberSaveable { mutableStateOf(false) }
                LessonTextButton(onClick = { confirmRemove = true }) {
                    Text(w.t("Delete holiday period", "Удалить период каникул", "Șterge perioada de vacanță"), color = colors.error)
                }
                if (confirmRemove) LessonDialog(
                    onDismissRequest = { confirmRemove = false },
                    title = { Text(w.t("Delete this holiday period?", "Удалить этот период каникул?", "Ștergi această perioadă?")) },
                    confirmButton = { LessonTextButton(onClick = { confirmRemove = false; onRemove() }) { Text(w.delete) } },
                    dismissButton = { LessonTextButton(onClick = { confirmRemove = false }) { Text(w.cancel) } },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LessonTextButton(onClick = onDismiss) { Text(w.cancel) }
                LessonButton(enabled = valid, modifier = Modifier.weight(1f), onClick = {
                    val first = start
                    val last = end
                    if (first != null && last != null && valid) onSave(first, last)
                }) { Text(w.t("Save holidays", "Сохранить каникулы", "Salvează vacanța")) }
            }
        }
    }
}

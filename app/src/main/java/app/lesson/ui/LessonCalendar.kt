package app.lesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

@Composable
internal fun LessonCalendar(
    selectedDate: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    dateEnabled: (LocalDate) -> Boolean = { true },
    yearRange: IntRange = 1900..2100,
    onSelect: (Long) -> Unit,
) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val years = remember(selectedDate.year, yearRange) {
        (minOf(yearRange.first, selectedDate.year)..maxOf(yearRange.last, selectedDate.year)).toList()
    }
    var year by rememberSaveable { mutableIntStateOf(selectedDate.year) }
    var month by rememberSaveable { mutableIntStateOf(selectedDate.monthValue) }
    var selected by rememberSaveable { mutableLongStateOf(selectedDate.toEpochDay()) }
    var choosingYear by rememberSaveable { mutableStateOf(false) }
    val shown = remember(year, month) { YearMonth.of(year, month) }
    val first = shown.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val rows = (offset + shown.lengthOfMonth() + 6) / 7
    val fullDate = remember(w.locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(w.locale) }
    fun moveMonth(delta: Long) {
        val shifted = shown.plusMonths(delta)
        if (shifted.year in years.first()..years.last()) {
            year = shifted.year
            month = shifted.monthValue
        }
    }
    LessonDialog(
        scrollBody = false,
        onDismissRequest = onDismiss,
        title = { Text(w.t("Choose a date", "Выбрать дату", "Alege o dată")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(shown.month.getDisplayName(TextStyle.FULL_STANDALONE, w.locale).replaceFirstChar { it.titlecase(w.locale) },
                            style = MaterialTheme.typography.titleMedium)
                        LessonTextButton(
                            onClick = { choosingYear = !choosingYear },
                            contentPadding = PaddingValues(0.dp),
                        ) { Text(year.toString(), style = MaterialTheme.typography.labelLarge) }
                    }
                    if (!choosingYear) {
                        LessonIconButton(onClick = { moveMonth(-1) }, enabled = shown.plusMonths(-1).year >= years.first()) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, w.t("Previous month", "Предыдущий месяц", "Luna precedentă"))
                        }
                        LessonIconButton(onClick = { moveMonth(1) }, enabled = shown.plusMonths(1).year <= years.last()) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, w.t("Next month", "Следующий месяц", "Luna următoare"))
                        }
                    }
                }
                if (choosingYear) {
                    LazyColumn(state = rememberLazyListState((year - years.first()).coerceAtLeast(0)),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 232.dp).selectableGroup()) {
                        items(years, key = { it }) { option ->
                            LessonTextButton(onClick = { year = option; choosingYear = false }, modifier = Modifier.fillMaxWidth()) {
                                Text(option.toString(), color = if (option == year) colors.primary else colors.onSurface)
                            }
                        }
                    }
                } else Column(Modifier.heightIn(max = 274.dp).verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth()) {
                        DayOfWeek.entries.forEach { day ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(day.getDisplayName(TextStyle.NARROW, w.locale), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                    color = colors.onSurfaceVariant)
                            }
                        }
                    }
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(rows) { week ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                repeat(7) { column ->
                                    val number = week * 7 + column - offset + 1
                                    if (number !in 1..shown.lengthOfMonth()) Spacer(Modifier.weight(1f))
                                    else {
                                        val day = shown.atDay(number)
                                        val epoch = day.toEpochDay()
                                        val chosen = selected == epoch
                                        val current = day == today
                                        val enabled = dateEnabled(day)
                                        val fill = when {
                                            chosen -> colors.primary
                                            current -> colors.primaryContainer
                                            else -> colors.surfaceContainerHigh
                                        }
                                        val ink = when {
                                            chosen -> colors.onPrimary
                                            current -> accentAgainst(colors.primary, fill, 4.5f)
                                            !enabled -> colors.onSurfaceVariant.copy(alpha = .48f)
                                            else -> colors.onSurface
                                        }
                                        Column(
                                            Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                                .background(fill).selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = { selected = epoch })
                                                .semantics(mergeDescendants = true) {
                                                    contentDescription = day.format(fullDate)
                                                    if (current) stateDescription = w.today
                                                },
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            Text(number.toString(), Modifier.clearAndSetSemantics {}, color = ink, style = MaterialTheme.typography.labelMedium)
                                            if (current) Spacer(Modifier.size(3.dp).background(ink, CircleShape))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            LessonButton(onClick = { onSelect(selected) }, enabled = dateEnabled(LocalDate.ofEpochDay(selected))) { Text(w.save) }
        },
        dismissButton = { LessonTextButton(onClick = onDismiss) { Text(w.cancel) } },
    )
}

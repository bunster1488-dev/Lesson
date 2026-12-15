package app.lesson.ui

import android.os.Bundle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.lesson.data.GradeEntity
import app.lesson.data.SubjectEntity
import java.text.NumberFormat
import kotlin.math.ceil

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GradeForecast(subjects: List<SubjectEntity>, grades: List<GradeEntity>, initialSubject: Long, gradeScale: Int = 10) {
    val w = LocalWords.current
    var selected by rememberSaveable { mutableLongStateOf(initialSubject) }
    LaunchedEffect(initialSubject) { if (initialSubject != 0L) selected = initialSubject }
    val subject = subjects.firstOrNull { it.id == selected } ?: subjects.firstOrNull()
    if (subject == null) {
        Text(w.t("Add a subject in Progress to calculate a grade.", "Добавь предмет в «Успехах», чтобы рассчитать оценку.", "Adaugă o disciplină pentru a calcula nota."), Modifier.padding(24.dp))
        return
    }
    var entries by rememberSaveable { mutableStateOf(Bundle()) }
    var target by rememberSaveable { mutableStateOf("") }
    var forecast by rememberSaveable { mutableStateOf(false) }
    val numbers = entries.getIntArray(subject.id.toString()) ?: IntArray(0)
    val average = numbers.takeIf { it.isNotEmpty() }?.average()
    val averages = subjects.mapNotNull { item ->
        entries.getIntArray(item.id.toString())?.takeIf { it.isNotEmpty() }?.average()
    }
    val overall = averages.takeIf { it.isNotEmpty() }?.average()
    val goal = target.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..gradeScale.toDouble() }
    val format = remember(w.locale) { NumberFormat.getNumberInstance(w.locale).apply { maximumFractionDigits = 2 } }
    fun update(values: IntArray) {
        entries = Bundle(entries).apply { putIntArray(subject.id.toString(), values) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            subjects.forEach { item ->
                val scores = entries.getIntArray(item.id.toString())
                val suffix = scores?.takeIf { it.isNotEmpty() }?.let { " · " + format.format(it.average()) }.orEmpty()
                LessonFilterChip(item.id == subject.id, { selected = item.id }, { Text(item.name + suffix) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LessonFilterChip(!forecast, { forecast = false }, { Text(w.t("Quick average", "Быстрый расчёт", "Medie rapidă")) })
            LessonFilterChip(forecast, { forecast = true }, { Text(w.t("Journal forecast", "Прогноз по журналу", "Prognoză din catalog")) })
        }
        if (forecast) {
            key(subject.id) {
                val baseline = remember(grades, subject.id) { journalForecastBaseline(grades, subject.id) }
                JournalForecast(baseline, gradeScale)
            }
        } else {
            LessonTextField(
                target, { target = it.take(8) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(w.t("Target average (1–$gradeScale)", "Желаемый средний балл (1–$gradeScale)", "Media dorită (1–$gradeScale)")) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true, isError = target.isNotBlank() && goal == null,
            )
            LessonFeaturePanel(LessonFeature.Study) {
                    Text(subject.name, style = MaterialTheme.typography.titleMedium)
                    Text(average?.let(format::format) ?: "—", style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"))
                    if (overall != null) Text(w.t("Across entered subjects: ", "Средний по введённым предметам: ", "Media disciplinelor introduse: ") + format.format(overall))
                    if (goal != null && overall != null) {
                        val span = (gradeScale - 1).toDouble()
                        val targetFraction = ((goal - 1) / span).toFloat()
                        val markerColor = MaterialTheme.colorScheme.onSurface
                        LinearProgressIndicator(
                            progress = { ((overall - 1) / span).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).drawWithContent {
                                drawContent()
                                val fraction = if (layoutDirection == LayoutDirection.Rtl) 1 - targetFraction else targetFraction
                                val stroke = 2.dp.toPx()
                                val x = stroke / 2 + (size.width - stroke).coerceAtLeast(0f) * fraction
                                drawLine(markerColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = stroke)
                            },
                        )
                        Text(w.t("Target: ", "Цель: ", "Țintă: ") + format.format(goal), style = MaterialTheme.typography.labelMedium)
                        val gap = goal - overall
                        Text(if (gap <= 1e-9) w.t("Target met", "Цель достигнута", "Țintă atinsă")
                        else w.t("To reach your target: +", "До цели: +", "Până la țintă: +") + format.format(gap))
                    }
            }
            Text(w.t("Tap to add a grade", "Нажми, чтобы добавить оценку", "Atinge pentru a adăuga o notă"))
            for (row in (1..gradeScale).chunked(5)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (number in row) {
                        LessonOutlinedButton(
                            onClick = { update(numbers + number) },
                            enabled = numbers.size < 500,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 0.dp),
                        ) { Text(number.toString()) }
                    }
                }
            }
            if (numbers.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    numbers.forEach { number ->
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Text(number.toString(), Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LessonTextButton(onClick = { update(numbers.copyOf(numbers.size - 1)) }) {
                        Text(w.t("Undo last", "Убрать последнюю", "Anulează ultima"))
                    }
                    LessonTextButton(onClick = { update(IntArray(0)) }) {
                        Text(w.t("Clear subject", "Очистить предмет", "Golește disciplina"))
                    }
                }
            }
            Text(w.t("The overall result gives every subject equal weight. These grades are separate from the journal.", "В общем среднем каждый предмет имеет одинаковый вес. Введённые оценки не записываются в журнал.", "Toate disciplinele au aceeași pondere în media generală. Notele introduse nu sunt salvate în catalog."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun JournalForecast(baseline: JournalForecastBaseline, gradeScale: Int) {
    val w = LocalWords.current
    var maximum by rememberSaveable { mutableStateOf(baseline.latestMax?.toString() ?: gradeScale.toString()) }
    var target by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("1") }
    fun String.number() = replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    val scale = maximum.number()?.takeIf { it > 0 }
    val goal = target.number()?.takeIf { it >= 0 && scale != null && it <= scale }
    val nextWeight = weight.number()?.takeIf { it > 0 && it <= 10_000 }
    val totalWeight = baseline.totalWeight
    val weightedScore = baseline.weightedScore
    val required = if (scale != null && goal != null && nextWeight != null)
        ((goal / scale) * (totalWeight + nextWeight) - weightedScore) / nextWeight else null
    val format = remember(w.locale) { NumberFormat.getNumberInstance(w.locale).apply { maximumFractionDigits = 2 } }
    if (totalWeight > 0) Text(w.t("Current weighted average: ", "Текущая средневзвешенная: ", "Media ponderată curentă: ") + format.format(weightedScore / totalWeight * 100) + "%")
    LessonTextField(maximum, { maximum = it.take(18) }, label = { Text(w.t("Maximum score", "Максимум баллов", "Punctaj maxim")) }, singleLine = true, isError = scale == null)
    LessonTextField(target, { target = it.take(18) }, label = { Text(w.t("Target average", "Желаемый средний балл", "Media dorită")) }, singleLine = true, isError = target.isNotBlank() && goal == null)
    LessonTextField(weight, { weight = it.take(18) }, label = { Text(w.t("Weight of the next grade", "Вес следующей оценки", "Ponderea notei următoare")) }, singleLine = true, isError = nextWeight == null)
    if (required != null && scale != null) {
        val threshold = if (required <= 0) 0.0 else ceil(required * scale * 100 - 1e-10) / 100
        Text(
            if (required > 1 + 1e-12) w.t("One grade cannot reach this target.", "Одной оценкой такую цель не достичь.", "O singură notă nu ajunge pentru această medie.")
            else w.t("Needed on the next assignment: ", "Нужно на следующей работе: ", "Necesar la următoarea lucrare: ") + format.format(threshold.coerceAtMost(scale)),
            style = MaterialTheme.typography.titleLarge,
        )
    }
    Text(w.t("Uses all grades for this subject. Forecasts do not change your journal.", "Расчёт учитывает все оценки по предмету. Прогноз не меняет журнал.", "Calculul folosește toate notele disciplinei. Prognoza nu modifică jurnalul."), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

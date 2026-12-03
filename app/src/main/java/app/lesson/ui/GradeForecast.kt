package app.lesson.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lesson.data.GradeEntity
import app.lesson.data.SubjectEntity
import java.text.NumberFormat
import kotlin.math.ceil

@Composable
internal fun GradeForecast(subjects: List<SubjectEntity>, grades: List<GradeEntity>, initialSubject: Long) {
    val w = LocalWords.current
    var selected by rememberSaveable { mutableLongStateOf(initialSubject) }
    val subject = subjects.firstOrNull { it.id == selected } ?: subjects.firstOrNull()
    if (subject == null) {
        Text(w.t("Add a subject in Progress to calculate a grade.", "Добавь предмет в «Успехах», чтобы рассчитать оценку.", "Adaugă o disciplină pentru a calcula nota."), Modifier.padding(24.dp))
        return
    }
    val saved = remember(grades, subject.id) { grades.filter { it.subjectId == subject.id } }
    key(subject.id) {
        var maximum by rememberSaveable { mutableStateOf(saved.maxByOrNull { it.dateEpochDay }?.maxValue?.toString() ?: "10") }
        var target by rememberSaveable { mutableStateOf("") }
        var weight by rememberSaveable { mutableStateOf("1") }
        fun String.number() = replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() }
        val scale = maximum.number()?.takeIf { it > 0 }
        val goal = target.number()?.takeIf { it >= 0 && scale != null && it <= scale }
        val nextWeight = weight.number()?.takeIf { it > 0 && it <= 10_000 }
        val totalWeight = saved.sumOf { it.weight }
        val weightedScore = saved.sumOf { (it.value / it.maxValue) * it.weight }
        val required = if (scale != null && goal != null && nextWeight != null)
            ((goal / scale) * (totalWeight + nextWeight) - weightedScore) / nextWeight else null
        val format = remember(w.locale) { NumberFormat.getNumberInstance(w.locale).apply { maximumFractionDigits = 2 } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                subjects.forEach { item -> FilterChip(item.id == subject.id, { selected = item.id }, { Text(item.name) }) }
            }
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
    }
}

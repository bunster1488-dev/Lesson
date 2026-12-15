@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lesson.data.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun ProgressScreen(
    subjects: List<SubjectEntity>,
    grades: List<GradeEntity>,
    onAdd: (String) -> Unit,
    onEdit: (EditRequest) -> Unit,
    onDelete: (Any) -> Unit,
    onForecast: (Long) -> Unit = {},
) {
    val w = LocalWords.current
    var selected by rememberSaveable { mutableLongStateOf(0) }
    var startDate by rememberSaveable { mutableStateOf<Long?>(null) }
    var endDate by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosingDates by rememberSaveable { mutableStateOf(false) }
    var analyticsOpen by rememberSaveable { mutableStateOf(false) }
    val gradeListState = rememberLazyListState()
    if (analyticsOpen) {
        BackHandler(enabled = LocalLessonPageActive.current) { analyticsOpen = false }
        StudyAnalyticsScreen(subjects, onBack = { analyticsOpen = false })
        return
    }
    val filteredByDate = remember(grades, startDate, endDate) {
        val first = startDate
        val last = endDate
        if (first == null || last == null) grades
        else grades.filter { it.dateEpochDay in first..last }
    }
    val gradesBySubject = remember(filteredByDate) { filteredByDate.groupBy { it.subjectId } }
    val subjectsById = remember(subjects) { subjects.associateBy(SubjectEntity::id) }
    val subjectMeans = remember(gradesBySubject) { gradesBySubject.mapValues { (_, values) -> stableGradePercentage(values) } }
    val overallMean = remember(filteredByDate) { stableGradePercentage(filteredByDate) }
    val filtered = if (selected == 0L) filteredByDate else gradesBySubject[selected].orEmpty()
    val plainMean = remember(filtered) {
        if (filtered.isEmpty()) null else filtered.sumOf { it.value / it.maxValue } / filtered.size * 100
    }
    val mean = if (selected == 0L) overallMean else subjectMeans[selected]
    val visibleSubjects = remember(subjects, selected) { if (selected == 0L) subjects else subjects.filter { it.id == selected } }
    val dateFormatter = remember(w.locale) { DateTimeFormatter.ofPattern("d MMM yyyy", w.locale) }
    // The journal receives the newest entries first from Room. Plot those same entries in reading order.
    val recent = remember(filtered) { filtered.take(12).asReversed() }
    val filterLabel = w.t("Date range", "Период", "Perioadă")
    if (choosingDates) {
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = startDate?.times(MILLIS_PER_DAY),
            initialSelectedEndDateMillis = endDate?.times(MILLIS_PER_DAY)
        )
        DatePickerDialog(
            onDismissRequest = { choosingDates = false },
            confirmButton = {
                LessonTextButton(
                    enabled = picker.selectedEndDateMillis != null,
                    onClick = {
                        startDate = picker.selectedStartDateMillis?.let { Math.floorDiv(it, MILLIS_PER_DAY) }
                        endDate = picker.selectedEndDateMillis?.let { Math.floorDiv(it, MILLIS_PER_DAY) }
                        choosingDates = false
                    }
                ) { Text(w.t("Apply", "Применить", "Aplică")) }
            },
            dismissButton = { LessonTextButton(onClick = { choosingDates = false }) { Text(w.cancel) } }
        ) {
            DateRangePicker(state = picker, modifier = Modifier.heightIn(max = 460.dp))
        }
    }
    val dockClearance = lessonDockClearance() + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize(),
        state = gradeListState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = maxOf(96.dp, dockClearance)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (grades.isNotEmpty()) item {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val first = startDate
                val last = endDate
                val periodLabel = if (first == null || last == null) filterLabel else {
                    "${LocalDate.ofEpochDay(first).format(dateFormatter)} – ${LocalDate.ofEpochDay(last).format(dateFormatter)}"
                }
                LessonOutlinedButton(onClick = { choosingDates = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(periodLabel, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.ExpandMore, contentDescription = null)
                }
                if (first != null && last != null) {
                    LessonIconButton(onClick = { startDate = null; endDate = null }) {
                        Icon(Icons.Outlined.Close, w.t("Clear dates", "Сбросить даты", "Șterge perioada"))
                    }
                }
            }
        }
        if (grades.isEmpty()) item {
            val needsSubject = subjects.isEmpty()
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = lessonTabShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Text(
                        if (needsSubject) w.t("Start tracking your progress", "Начните отслеживать успехи", "Începe să-ți urmărești progresul") else w.t("Add your first grade", "Добавьте первую оценку", "Adaugă prima notă"),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        if (needsSubject) w.t("Add a subject first. Your averages and subject history will appear here as you record grades.", "Сначала добавьте предмет. Здесь появятся средний балл и история, когда вы внесёте оценки.", "Adaugă mai întâi o disciplină. Mediile și istoricul vor apărea aici după ce înregistrezi note.")
                        else w.t("Record a grade to see your averages and history by subject. Each grade keeps its own scale and weight.", "Внесите оценку, чтобы увидеть средний балл и историю по предметам. У каждой оценки своя шкала и вес.", "Înregistrează o notă pentru a vedea media și istoricul pe discipline. Fiecare notă își păstrează scara și ponderea."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LessonButton(onClick = { onAdd(if (needsSubject) "subject" else "grade") }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (needsSubject) w.t("Add first subject", "Добавить первый предмет", "Adaugă prima disciplină") else w.t("Add a grade", "Добавить оценку", "Adaugă o notă"))
                    }
                }
            }
        }
        if (grades.isNotEmpty()) item(key = "grade-overview") {
            GradeOverview(mean, plainMean, filtered.size, recent, subjectsById, dateFormatter)
        }
        item(key = "progress-tools") {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < (310 * LocalDensity.current.fontScale).dp
                val openAnalytics = { analyticsOpen = true }
                val openForecast = { onForecast(selected) }
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProgressTools(Modifier.fillMaxWidth(), Modifier.fillMaxWidth(), openAnalytics, openForecast)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProgressTools(Modifier.weight(1f), Modifier.weight(1f), openAnalytics, openForecast)
                    }
                }
            }
        }
        if (subjects.isNotEmpty()) item {
            Column {
                SectionTitle(w.t("By subject", "По предметам", "Pe discipline"), w.add, { onAdd("grade") })
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LessonFilterChip(selected == 0L, { selected = 0L }, label = { Text(w.t("All", "Все", "Toate")) })
                    subjects.forEach { subject ->
                        LessonFilterChip(selected == subject.id, { selected = subject.id }, label = { Text(subject.name) })
                    }
                }
            }
        }
        items(visibleSubjects, key = { "subject-${it.id}" }) { subject ->
            SubjectGradeRow(subject, subjectMeans[subject.id], gradesBySubject[subject.id]?.size ?: 0)
        }
        if (grades.isNotEmpty()) item(key = "grade-journal-heading") {
            Column {
                SectionTitle(w.t("Grade journal", "Журнал оценок", "Catalog de note"))
                if (filtered.isEmpty()) Text(
                    w.t("No grades match the current filters", "Нет оценок по выбранным фильтрам", "Nicio notă nu corespunde filtrelor"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (grades.isNotEmpty()) items(filtered, key = { "grade-${it.id}" }) { grade ->
            val dateLabel = remember(grade.dateEpochDay, dateFormatter) { LocalDate.ofEpochDay(grade.dateEpochDay).format(dateFormatter) }
            GradeJournalRow(
                grade, subjectsById[grade.subjectId], dateLabel,
                onEdit = { onEdit(EditRequest("grade", grade)) }, onDelete = { onDelete(grade) },
            )
        }
    }
}

@Composable
private fun ProgressTools(
    analyticsModifier: Modifier,
    forecastModifier: Modifier,
    onAnalytics: () -> Unit,
    onForecast: () -> Unit,
) {
    val w = LocalWords.current
    LessonOutlinedButton(onClick = onAnalytics, modifier = analyticsModifier.heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.Timeline, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(w.studyAnalyticsTitle, modifier = Modifier.weight(1f))
    }
    LessonOutlinedButton(onClick = onForecast, modifier = forecastModifier.heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(w.t("Grade calculator", "Калькулятор оценок", "Calculator de note"), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun GradeOverview(
    mean: Double?,
    simpleMean: Double?,
    count: Int,
    recent: List<GradeEntity>,
    subjects: Map<Long, SubjectEntity>,
    dateFormatter: DateTimeFormatter,
) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), color = palette.surfaceContainer, shape = lessonTabShape(26.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                w.t("Weighted average", "Средневзвешенный результат", "Media ponderată"),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                mean?.let { "${number(it)}%" } ?: "—",
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "'tnum'"),
            )
            simpleMean?.let {
                Text(
                    w.t("Simple average", "Средний балл", "Media simplă") + " · ${number(it)}%",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                w.t("Grades included", "Оценок учтено", "Note incluse") + " · $count",
                color = palette.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            )
            if (recent.size >= 2) {
                Spacer(Modifier.height(2.dp))
                RecentGradeChart(recent, subjects, dateFormatter)
            }
        }
    }
}

@Composable
private fun RecentGradeChart(
    grades: List<GradeEntity>,
    subjects: Map<Long, SubjectEntity>,
    dateFormatter: DateTimeFormatter,
) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    val title = w.t("Recent grades", "Последние оценки", "Note recente")
    val shortDate = remember(w.locale) { DateTimeFormatter.ofPattern("d MMM", w.locale) }
    val first = LocalDate.ofEpochDay(grades.first().dateEpochDay)
    val last = LocalDate.ofEpochDay(grades.last().dateEpochDay)
    val spokenValues = remember(grades, subjects, dateFormatter) {
        grades.joinToString("; ") { grade ->
            val subject = subjects[grade.subjectId]?.name.orEmpty()
            val date = LocalDate.ofEpochDay(grade.dateEpochDay).format(dateFormatter)
            "$date, $subject, ${number(grade.value)}/${number(grade.maxValue)}"
        }
    }
    val bars = remember(grades, subjects, palette.primary, palette.surfaceContainer) {
        grades.map { grade ->
            val color = subjects[grade.subjectId]?.let { Color(it.color) } ?: palette.primary
            (grade.value / grade.maxValue).toFloat() to accentAgainst(color, palette.surfaceContainer, 3f)
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text("0–100%", style = MaterialTheme.typography.labelMedium, color = palette.onSurfaceVariant)
    }
    Canvas(
        Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = "$title. $spokenValues" },
    ) {
        val slot = size.width / bars.size
        val width = minOf(slot * .65f, 20.dp.toPx())
        val radius = CornerRadius(minOf(width / 2f, 3.dp.toPx()))
        val baseline = size.height - .5f
        drawLine(palette.outlineVariant, Offset(0f, baseline / 2f), Offset(size.width, baseline / 2f))
        drawLine(palette.outlineVariant, Offset(0f, baseline), Offset(size.width, baseline))
        bars.forEachIndexed { index, (percentage, color) ->
            val x = (index + .5f) * slot - width / 2f
            if (percentage == 0f) {
                drawLine(color, Offset(x, baseline), Offset(x + width, baseline), strokeWidth = 1.dp.toPx())
            } else {
                val height = (baseline * percentage).coerceAtLeast(1f)
                drawRoundRect(color, Offset(x, baseline - height), Size(width, height), radius)
            }
        }
    }
    Text(
        if (first == last) first.format(shortDate) else "${first.format(shortDate)} – ${last.format(shortDate)}",
        color = palette.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
    )
}

@Composable
private fun SubjectGradeRow(subject: SubjectEntity, result: Double?, count: Int) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    val subjectColor = remember(subject.color, palette.surfaceContainerLow) {
        accentAgainst(Color(subject.color), palette.surfaceContainerLow, 3f)
    }
    Surface(Modifier.fillMaxWidth().graphiteScrollReveal(), shape = lessonTabShape(14.dp), color = palette.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(8.dp).background(subjectColor, CircleShape))
                Text(subject.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(result?.let { "${number(it)}%" } ?: "—", style = MaterialTheme.typography.titleMedium)
            }
            if (result != null) {
                Box(Modifier.fillMaxWidth().height(4.dp).background(palette.surfaceContainerHighest, CircleShape)) {
                    Spacer(Modifier.fillMaxWidth((result / 100).toFloat()).fillMaxHeight().background(subjectColor, CircleShape))
                }
                Text(
                    w.t("Grades", "Оценок", "Note") + " · $count",
                    style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GradeJournalRow(
    grade: GradeEntity,
    subject: SubjectEntity?,
    dateLabel: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().graphiteScrollReveal()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClick = onEdit)
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(subject?.name.orEmpty(), style = MaterialTheme.typography.titleSmall)
                    Text(
                        listOf(grade.label, dateLabel, "×${number(grade.weight)}").filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                    )
                }
                Surface(shape = lessonTabShape(10.dp), color = palette.surfaceContainerHigh) {
                    Text(
                        "${number(grade.value)}/${number(grade.maxValue)}",
                        Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "'tnum'"),
                    )
                }
            }
            ItemMenu(onEdit, onDelete)
        }
        HorizontalDivider(color = palette.outlineVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

/** Normalising weights first avoids losing valid subnormal weights to multiplication underflow. */
private fun stableGradePercentage(grades:List<GradeEntity>):Double? {
    if(grades.isEmpty())return null
    val largest=grades.maxOf{it.weight}
    var total=0.0
    var weighted=0.0
    for(grade in grades){val relative=grade.weight/largest;total+=relative;weighted+=(grade.value/grade.maxValue)*relative}
    return (weighted/total*100.0).coerceIn(0.0,100.0)
}

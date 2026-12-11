@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import android.content.res.Configuration
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.data.HomeTimeSummary
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.SchoolDayTime
import app.lesson.data.SchoolTimeSummary
import app.lesson.data.StudyAnalyticsRepository
import app.lesson.data.StudyPeriod
import app.lesson.data.SubjectEntity
import app.lesson.data.SubjectStudyTime
import app.lesson.visual.VisualStudyTimeBar
import app.lesson.visual.VisualStudyTimeColumn
import app.lesson.visual.VisualStudyTimeRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

internal val Words.studyAnalyticsTitle get() = t("Study time", "Учебное время", "Timp de studiu")

private const val UTC_DAY_MILLIS = 86_400_000L

private data class HomeAnalyticsResult(
    val dates: ClosedRange<LocalDate>,
    val summary: HomeTimeSummary? = null,
)

private data class AnalyticsResult(
    val dates: ClosedRange<LocalDate>,
    val summary: SchoolTimeSummary? = null,
    val previousWeek: SchoolTimeSummary? = null,
    val failed: Boolean = false,
)

@Composable
internal fun StudyAnalyticsScreen(subjects: List<SubjectEntity>, onBack: () -> Unit) {
    val w = LocalWords.current
    val context = LocalContext.current
    val repository = remember(context) { StudyAnalyticsRepository(context) }
    val homeworkFlow = remember(context) { LessonDatabase.get(context).dao().observeHomework() }
    val homework by homeworkFlow.collectAsStateWithLifecycle(initialValue = null)
    var period by rememberSaveable { mutableStateOf(StudyPeriod.WEEK) }
    var anchor by rememberSaveable { mutableStateOf<Long?>(null) }
    var customStart by rememberSaveable { mutableStateOf<Long?>(null) }
    var customEnd by rememberSaveable { mutableStateOf<Long?>(null) }
    var showPeriods by rememberSaveable { mutableStateOf(false) }
    var showDates by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - value.second * 1000L - value.nano / 1_000_000L)
        }
    }
    val today = now.toLocalDate()
    val referenceDate = anchor?.let(LocalDate::ofEpochDay) ?: today
    val dates = if (period == StudyPeriod.CUSTOM && customStart != null && customEnd != null) {
        LocalDate.ofEpochDay(checkNotNull(customStart))..LocalDate.ofEpochDay(checkNotNull(customEnd))
    } else period.dates(referenceDate)
    // Elapsed minutes can only change within today's schedule during the day.
    val clockKey = if (today in dates) now.truncatedTo(ChronoUnit.MINUTES) else today.atStartOfDay()
    var result by remember { mutableStateOf<AnalyticsResult?>(null) }
    LaunchedEffect(repository, dates, period, retry, clockKey) {
        try {
            val summary = repository.schoolTime(dates, now)
            val previous = if (period == StudyPeriod.WEEK && summary.historicalDaysMissing == 0) {
                repository.schoolTime(dates.start.minusWeeks(1)..dates.endInclusive.minusWeeks(1), now)
                    .takeIf { it.historicalDaysMissing == 0 }
            } else null
            result = AnalyticsResult(dates, summary, previous)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result = AnalyticsResult(dates, failed = true)
        }
    }
    var homeResult by remember { mutableStateOf<HomeAnalyticsResult?>(null) }
    val zone = ZoneId.systemDefault()
    LaunchedEffect(repository, dates, zone, retry) {
        try {
            homeResult = HomeAnalyticsResult(dates, repository.homeTime(dates, zone))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            homeResult = HomeAnalyticsResult(dates)
        }
    }
    val home = homeResult?.takeIf { it.dates == dates }
    val current = result?.takeIf { it.dates == dates }
    val summary = current?.summary
    val previousWeek = current?.previousWeek
    val assigned = remember(homework, dates) {
        homework?.filter { it.dueEpochDay in dates.start.toEpochDay()..dates.endInclusive.toEpochDay() }
            ?.groupBy(HomeworkEntity::subjectId)
    }
    val timedSubjects = summary?.subjects.orEmpty().associateBy(SubjectStudyTime::id)
    val previousSubjects = previousWeek?.subjects.orEmpty().associateBy(SubjectStudyTime::id)
    val homeSubjects = home?.summary?.subjectMillis.orEmpty()
    val subjectNames = remember(subjects) { subjects.associate { it.id to it.name } }
    val subjectIds = remember(timedSubjects, previousSubjects, homeSubjects, assigned) {
        (timedSubjects.keys + previousSubjects.keys + homeSubjects.keys + assigned.orEmpty().keys)
            .sortedByDescending { timedSubjects[it]?.minutes ?: 0 }
    }
    val format = remember(w.language) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(w.locale) }
    val timeFormat = remember(w.language) { MeasureFormat.getInstance(w.locale, MeasureFormat.FormatWidth.SHORT) }

    if (showPeriods) {
        StudyPeriodDialog(period, onDismiss = { showPeriods = false }) { choice ->
            showPeriods = false
            if (choice == StudyPeriod.CUSTOM) showDates = true
            else {
                period = choice
                anchor = null
            }
        }
    }
    if (showDates) {
        StudyDateRangeDialog(dates, onDismiss = { showDates = false }) { start, end ->
            customStart = start
            customEnd = end
            period = StudyPeriod.CUSTOM
            showDates = false
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "period") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LessonTextButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(w.t("Back to grades", "К оценкам", "Înapoi la note"))
                }
                AnalyticsHeading(w.studyAnalyticsTitle)
                LessonOutlinedButton(onClick = { showPeriods = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(w.periodLabel(period), modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.ExpandMore, contentDescription = null)
                }
                if (period == StudyPeriod.CUSTOM) {
                    LessonTextButton(onClick = { showDates = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(dateRangeLabel(dates, format))
                    }
                } else {
                    AnalyticsDateStepper(
                        label = dateRangeLabel(dates, format),
                        previousLabel = w.t("Previous period", "Предыдущий период", "Perioada precedentă"),
                        nextLabel = w.t("Next period", "Следующий период", "Perioada următoare"),
                        onPrevious = { anchor = dates.start.minusDays(1).toEpochDay() },
                        onNext = { anchor = dates.endInclusive.plusDays(1).toEpochDay() },
                    )
                }
            }
        }

        when {
            current?.failed == true -> item(key = "error") {
                AnalyticsCard {
                    AnalyticsHeading(w.t("Could not load study time", "Не удалось загрузить учебное время", "Timpul de studiu nu s-a putut încărca"))
                    LessonTextButton(onClick = { result = null; retry += 1 }) {
                        Text(w.t("Retry", "Повторить", "Încearcă din nou"))
                    }
                }
            }
            summary == null -> item(key = "loading") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(w.t("Loading study time…", "Загружается учебное время…", "Se încarcă timpul de studiu…"))
                    if (!LocalLessonReducedMotion.current) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            else -> {
                if (summary.days.isNotEmpty()) item(key = "school-total") {
                    SchoolOverview(summary, dates, format, timeFormat)
                }
                item(key = "coverage") {
                    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            w.t(
                                "Estimated from the timetable. Attendance has not been confirmed.",
                                "Время рассчитано по расписанию. Посещаемость не подтверждена.",
                                "Timp estimat pe baza orarului. Prezența nu este confirmată.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (summary.historicalDaysMissing > 0) {
                            val missing = summary.historicalDaysMissing
                            Text(
                                w.t(
                                    "Days without schedule history · $missing. Totals cover available days.",
                                    "Дней без истории расписания · $missing. Итоги рассчитаны по доступным дням.",
                                    "Zile fără istoric al orarului · $missing. Totalurile acoperă zilele disponibile.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item(key = "days") {
                    key(dates) { DailyStudyChart(dates, today, summary, format, timeFormat) }
                }
                if (period == StudyPeriod.WEEK) item(key = "comparison") {
                    SchoolWeekComparison(summary, previousWeek, timeFormat)
                }

            }
        }
        item(key = "home-time") { HomeStudyOverview(home, timeFormat) }
        item(key = "subjects-heading") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AnalyticsHeading(w.t("By subject", "По предметам", "Pe discipline"))
                Text(
                    w.t("Assignments and tests are grouped by due date.", "Задания и контрольные сгруппированы по сроку сдачи.", "Temele și testele sunt grupate după termenul de predare."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (subjectIds.isEmpty()) Text(w.t("No subject activity in the available data.", "В доступных данных нет активности по предметам.", "Nu există activitate pe discipline în datele disponibile."))
            }
        }
        val subjectScale = timedSubjects.values.maxOfOrNull(SubjectStudyTime::minutes) ?: 0
        items(subjectIds, key = { "study-subject-$it" }) { id ->
            val subject = timedSubjects[id]
            val previous = previousSubjects[id]
            val name = subject?.label?.takeIf(String::isNotBlank)
                ?: previous?.label?.takeIf(String::isNotBlank) ?: subjectNames[id]
            if (name != null) SubjectAnalyticsCard(
                name, subject, previous, homeSubjects[id], assigned?.get(id).orEmpty(), assigned != null,
                previousWeek != null, summary == null || summary.historicalDaysMissing > 0, subjectScale, timeFormat,
            )
        }
    }
}

private fun Words.periodLabel(period: StudyPeriod): String = when (period) {
    StudyPeriod.DAY -> t("Day", "День", "Zi")
    StudyPeriod.WEEK -> t("Week", "Неделя", "Săptămână")
    StudyPeriod.MONTH -> t("Month", "Месяц", "Lună")
    StudyPeriod.QUARTER -> t("Quarter", "Квартал", "Trimestru")
    StudyPeriod.SCHOOL_YEAR -> t("School year", "Учебный год", "An școlar")
    StudyPeriod.CUSTOM -> t("Custom period", "Свой период", "Perioadă personalizată")
}

@Composable
private fun StudyPeriodDialog(selected: StudyPeriod, onDismiss: () -> Unit, onSelect: (StudyPeriod) -> Unit) {
    val w = LocalWords.current
    LessonDialog(
        scrollBody = false,
        onDismissRequest = onDismiss,
        title = { Text(w.t("Date range", "Период", "Perioadă")) },
        text = {
            Column(Modifier.selectableGroup().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                StudyPeriod.entries.forEach { period ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected == period, role = Role.RadioButton, onClick = { onSelect(period) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LessonRadioButton(selected = selected == period, onClick = null)
                        Text(w.periodLabel(period))
                    }
                }
            }
        },
        confirmButton = { LessonTextButton(onClick = onDismiss) { Text(w.cancel) } },
    )
}

@Composable
private fun StudyDateRangeDialog(
    dates: ClosedRange<LocalDate>,
    onDismiss: () -> Unit,
    onApply: (Long, Long) -> Unit,
) {
    val w = LocalWords.current
    val initialConfiguration = LocalConfiguration.current
    val configuration = remember(initialConfiguration, w.language) {
        Configuration(initialConfiguration).apply { setLocale(w.locale) }
    }
    val context = LocalContext.current
    val localizedContext = remember(context, configuration) { context.createConfigurationContext(configuration) }
    CompositionLocalProvider(LocalContext provides localizedContext, LocalConfiguration provides configuration) {
        val datePickerYears = minOf(1900, dates.start.year)..maxOf(2100, dates.endInclusive.year)
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = dates.start.toEpochDay() * UTC_DAY_MILLIS,
            initialSelectedEndDateMillis = dates.endInclusive.toEpochDay() * UTC_DAY_MILLIS,
            yearRange = datePickerYears,
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                val start = picker.selectedStartDateMillis
                val end = picker.selectedEndDateMillis
                LessonTextButton(enabled = start != null && end != null, onClick = {
                    if (start != null && end != null) onApply(Math.floorDiv(start, UTC_DAY_MILLIS), Math.floorDiv(end, UTC_DAY_MILLIS))
                }) { Text(w.t("Apply", "Применить", "Aplică")) }
            },
            dismissButton = { LessonTextButton(onClick = onDismiss) { Text(w.cancel) } },
        ) {
            DateRangePicker(state = picker, modifier = Modifier.weight(1f, fill = false))
        }
    }
}

@Composable
private fun AnalyticsDateStepper(
    label: String,
    previousLabel: String,
    nextLabel: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    previousEnabled: Boolean = true,
    nextEnabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LessonIconButton(onPrevious, enabled = previousEnabled) { Icon(Icons.Outlined.ChevronLeft, previousLabel) }
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        LessonIconButton(onNext, enabled = nextEnabled) { Icon(Icons.Outlined.ChevronRight, nextLabel) }
    }
}

private fun dateRangeLabel(dates: ClosedRange<LocalDate>, format: DateTimeFormatter): String =
    if (dates.start == dates.endInclusive) dates.start.format(format)
    else "${dates.start.format(format)} – ${dates.endInclusive.format(format)}"

private fun MeasureFormat.time(minutes: Int): String {
    val hours = minutes / 60
    val remainder = minutes % 60
    return when {
        hours == 0 -> formatMeasures(Measure(remainder, MeasureUnit.MINUTE))
        remainder == 0 -> formatMeasures(Measure(hours, MeasureUnit.HOUR))
        else -> formatMeasures(Measure(hours, MeasureUnit.HOUR), Measure(remainder, MeasureUnit.MINUTE))
    }
}

@Composable
private fun AnalyticsHeading(label: String) {
    Text(label, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun AnalyticsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = lessonTabShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun SchoolOverview(
    summary: SchoolTimeSummary,
    dates: ClosedRange<LocalDate>,
    dateFormat: DateTimeFormatter,
    timeFormat: MeasureFormat,
) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    val weeklyAverage = summary.averageWeek
    AnalyticsCard {
        Text(
            w.t("Scheduled school time", "Школьное время по расписанию", "Timp școlar conform orarului"),
            modifier = Modifier.lessonHeadingMarker().semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(timeFormat.time(summary.schoolMinutes), style = MaterialTheme.typography.displaySmall)
        if (summary.schoolMinutes > 0) {
            val colors = listOf(palette.primary, palette.tertiary, palette.secondary)
            VisualStudyTimeRing(
                listOf(summary.lessonMinutes, summary.breakMinutes, summary.windowMinutes),
                colors,
                Modifier.align(Alignment.CenterHorizontally).size(132.dp),
            )
            AnalyticsLegend(colors[0], w.t("Lessons", "Уроки", "Lecții"), timeFormat.time(summary.lessonMinutes))
            AnalyticsLegend(colors[1], w.t("School breaks", "Перемены", "Pauze la școală"), timeFormat.time(summary.breakMinutes))
            AnalyticsLegend(colors[2], w.t("Gaps in the timetable", "Окна в расписании", "Ferestre în orar"), timeFormat.time(summary.windowMinutes))
        }
        AnalyticsMetric(w.t("Extracurricular time outside school hours", "Внеклассные занятия вне школьных часов", "Activități extrașcolare în afara orelor de școală"), timeFormat.time(summary.extraMinutes))
        AnalyticsMetrics(
            w.t("Elapsed on the timetable", "Прошло по расписанию", "Timp scurs conform orarului") to timeFormat.time(summary.elapsedMinutes),
            w.t("Remaining on the timetable", "Осталось по расписанию", "Timp rămas conform orarului") to timeFormat.time(summary.remainingMinutes),
            w.t("Average per school day", "В среднем за учебный день", "Medie pe zi de școală") to
                summary.averageSchoolDay.takeIf { summary.schoolDays > 0 }?.let(timeFormat::time),
            w.t("Average per week", "В среднем за неделю", "Medie pe săptămână") to weeklyAverage?.let(timeFormat::time),
        )
        val weeks = summary.weeksInPeriod
        val days = summary.schoolDays
        if (days > 0 || weeklyAverage != null) {
            Text(
                if (weeklyAverage == null) {
                    w.t("School days in available data · $days", "Учебных дней в доступных данных · $days", "Zile școlare în datele disponibile · $days")
                } else {
                    w.t(
                        "School days · $days. Calendar weeks touched · $weeks (Mon–Sun, including partial weeks).",
                        "Учебных дней · $days. Календарных недель в периоде · $weeks (пн–вс, включая неполные).",
                        "Zile școlare · $days. Săptămâni calendaristice incluse · $weeks (lun.–dum., inclusiv cele parțiale).",
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onSurfaceVariant,
            )
        }
        AnalyticsDisclosure(w.t("Schedule details", "Подробности расписания", "Detalii despre orar")) {
            AnalyticsMetrics(
                w.t("Number of lessons", "Количество уроков", "Număr de lecții") to summary.lessonCount.toString(),
                w.t("Number of breaks", "Количество перемен", "Număr de pauze") to summary.breakCount.toString(),
                w.t("Average lesson length", "Средняя длительность урока", "Durata medie a lecției") to
                    summary.lessonCount.takeIf { it > 0 }?.let { timeFormat.time(summary.lessonMinutes / it) },
                w.t("Average break length", "Средняя длительность перемены", "Durata medie a pauzei") to
                    summary.breakCount.takeIf { it > 0 }?.let { timeFormat.time(summary.breakMinutes / it) },
            )
            if (dates.start != dates.endInclusive) {
                summary.busiestDay?.let {
                    AnalyticsMetric(w.t("Busiest school day", "Самый загруженный учебный день", "Cea mai încărcată zi de școală"),
                        "${it.date.format(dateFormat)} · ${timeFormat.time(it.schoolMinutes)}")
                }
                summary.lightestDay?.let {
                    AnalyticsMetric(w.t("Lightest school day", "Самый свободный учебный день", "Cea mai lejeră zi de școală"),
                        "${it.date.format(dateFormat)} · ${timeFormat.time(it.schoolMinutes)}")
                }
            }
        }
    }
}

@Composable
private fun AnalyticsLegend(color: Color, label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
        modifier = Modifier.semantics(mergeDescendants = true) {},
    ) {
        Box(Modifier.padding(top = 5.dp).size(10.dp).background(color, CircleShape))
        Text("$label · $value", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AnalyticsMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun AnalyticsMetrics(vararg metrics: Pair<String, String?>) {
    val visible = metrics.filter { it.second != null }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val doubleColumns = maxWidth >= (288 * LocalDensity.current.fontScale).dp
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            visible.chunked(if (doubleColumns) 2 else 1).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    line.forEach { (label, value) ->
                        AnalyticsMetric(label, checkNotNull(value), Modifier.weight(1f))
                    }
                    if (doubleColumns && line.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun AnalyticsDisclosure(title: String, content: @Composable ColumnScope.() -> Unit) {
    val w = LocalWords.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val state = if (expanded) w.t("Expanded", "Развёрнуто", "Extins")
        else w.t("Collapsed", "Свёрнуто", "Restrâns")
    val reduced = LocalLessonReducedMotion.current
    LessonTextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = state },
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
    AnimatedVisibility(
        visible = expanded,
        enter = if (reduced) EnterTransition.None else fadeIn(),
        exit = if (reduced) ExitTransition.None else fadeOut(),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun DailyStudyChart(
    dates: ClosedRange<LocalDate>,
    today: LocalDate,
    summary: SchoolTimeSummary,
    format: DateTimeFormatter,
    timeFormat: MeasureFormat,
) {
    val w = LocalWords.current
    val initialDay = today.coerceIn(dates.start, dates.endInclusive)
    val initialPage = ChronoUnit.DAYS.between(dates.start, initialDay) / 7
    var page by rememberSaveable { mutableLongStateOf(initialPage) }
    var selected by rememberSaveable { mutableLongStateOf(initialDay.toEpochDay()) }
    val start = dates.start.plusWeeks(page)
    val end = minOf(start.plusDays(6), dates.endInclusive)
    val daily = remember(summary.days) { summary.days.associateBy(SchoolDayTime::date) }
    val scale = remember(summary.days) { summary.days.maxOfOrNull(SchoolDayTime::schoolMinutes) ?: 0 }
    val fullDate = remember(w.language) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(w.locale) }
    val dayOfMonth = remember(w.language) { DateTimeFormatter.ofPattern("d", w.locale) }
    val chosen = LocalDate.ofEpochDay(selected)

    AnalyticsCard {
        AnalyticsHeading(w.t("School time by day", "Школьное время по дням", "Timp școlar pe zile"))
        if (dates.endInclusive > dates.start.plusDays(6)) {
            AnalyticsDateStepper(
                label = dateRangeLabel(start..end, format),
                previousLabel = w.t("Previous days", "Предыдущие дни", "Zilele precedente"),
                nextLabel = w.t("Next days", "Следующие дни", "Zilele următoare"),
                previousEnabled = page > 0,
                nextEnabled = end < dates.endInclusive,
                onPrevious = { page -= 1; selected = dates.start.plusWeeks(page).toEpochDay() },
                onNext = { page += 1; selected = dates.start.plusWeeks(page).toEpochDay() },
            )
        }
        if (dates.start != dates.endInclusive) {
            val count = ChronoUnit.DAYS.between(start, end).toInt() + 1
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val minWidth = (32 * LocalDensity.current.fontScale).dp.coerceAtLeast(48.dp)
                val columnWidth = maxOf(minWidth, maxWidth / count)
                Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
                    repeat(count) { index ->
                        val date = start.plusDays(index.toLong())
                        val minutes = daily[date]?.schoolMinutes
                        val dateLabel = date.format(fullDate)
                        val spokenSummary = if (minutes == null) w.noStudyTimeHistory else timeFormat.time(minutes)
                        Column(
                            Modifier.width(columnWidth).heightIn(min = 48.dp).clip(lessonTabShape(12.dp))
                                .background(if (date == chosen) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                                .selectable(selected = date == chosen, role = Role.Tab, onClick = { selected = date.toEpochDay() })
                                .semantics { contentDescription = "$dateLabel, $spokenSummary" }
                                .padding(horizontal = 5.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            VisualStudyTimeColumn(minutes, scale, date == chosen, Modifier.width(20.dp).height(68.dp))
                            Text(date.format(dayOfMonth),
                                modifier = Modifier.clearAndSetSemantics {},
                                style = MaterialTheme.typography.labelMedium,
                                color = if (date == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            if (summary.historicalDaysMissing > 0) Text(
                w.t("A dash marks unavailable history.", "Прочерк означает отсутствие истории.", "Linia marchează istoricul indisponibil."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val day = daily[chosen]
        AnalyticsMetric(chosen.format(fullDate), day?.schoolMinutes?.let(timeFormat::time) ?: w.noStudyTimeHistory)
        if (day != null) {
            Text(
                if (chosen > today)
                    w.t("Planned timetable", "План по расписанию", "Orar planificat")
                else w.t("Timetable estimate", "Расчёт по расписанию", "Estimare conform orarului"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (day.lessonCount == 0 && day.extraMinutes == 0) Text(w.noClasses)
            if (day.lessonCount > 0 || day.extraMinutes > 0) {
                key(chosen) {
                    AnalyticsDisclosure(w.t("Day details", "Подробности дня", "Detaliile zilei")) {
                        AnalyticsMetrics(
                            w.t("Lessons", "Уроки", "Lecții") to timeFormat.time(day.lessonMinutes),
                            w.t("School breaks", "Перемены", "Pauze la școală") to timeFormat.time(day.breakMinutes),
                            w.t("Gaps in the timetable", "Окна в расписании", "Ferestre în orar") to timeFormat.time(day.windowMinutes),
                            w.t("Extracurricular time", "Внеклассные занятия", "Activități extrașcolare") to timeFormat.time(day.extraMinutes),
                            w.t("Number of lessons", "Количество уроков", "Număr de lecții") to day.lessonCount.toString(),
                            w.t("Number of breaks", "Количество перемен", "Număr de pauze") to day.breakCount.toString(),
                            w.t("Elapsed on the timetable", "Прошло по расписанию", "Timp scurs conform orarului") to timeFormat.time(day.elapsedMinutes),
                            w.t("Remaining on the timetable", "Осталось по расписанию", "Timp rămas conform orarului") to timeFormat.time(day.remainingMinutes),
                        )
                    }
                }
            }
        }
    }
}

private val Words.noStudyTimeHistory get() = t("Schedule history unavailable", "История расписания недоступна", "Istoricul orarului nu este disponibil")

@Composable
private fun SchoolWeekComparison(
    current: SchoolTimeSummary,
    previous: SchoolTimeSummary?,
    timeFormat: MeasureFormat,
) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    AnalyticsCard {
        AnalyticsHeading(w.t("Week comparison", "Сравнение недель", "Comparație între săptămâni"))
        if (previous == null) {
            Text(
                w.t("Comparison requires schedule coverage for both weeks.", "Для сравнения нужно расписание на обе недели.", "Comparația necesită date despre orar pentru ambele săptămâni."),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onSurfaceVariant,
            )
        } else {
            val max = maxOf(current.schoolMinutes, previous.schoolMinutes)
            AnalyticsMetric(w.t("Selected week", "Выбранная неделя", "Săptămâna selectată"), timeFormat.time(current.schoolMinutes))
            VisualStudyTimeBar(current.schoolMinutes, max, palette.primary)
            AnalyticsMetric(w.t("Previous week", "Предыдущая неделя", "Săptămâna precedentă"), timeFormat.time(previous.schoolMinutes))
            VisualStudyTimeBar(previous.schoolMinutes, max, palette.secondary)
        }
    }
}

@Composable
private fun SubjectAnalyticsCard(
    name: String,
    school: SubjectStudyTime?,
    previousWeek: SubjectStudyTime?,
    homeMillis: Long?,
    assignments: List<HomeworkEntity>,
    assignmentsAvailable: Boolean,
    canCompareWeeks: Boolean,
    partialHistory: Boolean,
    scale: Int,
    timeFormat: MeasureFormat,
) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    AnalyticsCard {
        Text(name, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (school != null || !partialHistory) {
            val minutes = school?.minutes ?: 0
            AnalyticsMetric(w.t("School time", "Время в школе", "Timp la școală"), timeFormat.time(minutes))
            VisualStudyTimeBar(minutes, scale, palette.primary)
        } else {
            Text(w.noStudyTimeHistory, style = MaterialTheme.typography.bodyMedium)
        }
        if (homeMillis != null) {
            AnalyticsMetric(
                w.t("Measured active time at home", "Замерено активного времени дома", "Timp activ măsurat acasă"),
                timeFormat.measuredTime(homeMillis),
            )
        }
        AnalyticsDisclosure(w.t("Subject details", "Подробности по предмету", "Detalii despre disciplină")) {
            AnalyticsMetrics(
                w.t("Number of lessons", "Количество уроков", "Număr de lecții") to
                    (school?.lessons?.toString() ?: "0".takeUnless { partialHistory }),
                w.t("Assignments due", "Задания к сдаче", "Teme cu termen") to
                    assignments.count { it.kind == "HOMEWORK" }.takeIf { assignmentsAvailable }?.toString(),
                w.t("Tests scheduled", "Контрольные", "Teste programate") to
                    assignments.count { it.kind == "EXAM" }.takeIf { assignmentsAvailable }?.toString(),
                w.t("School time last week", "Время в школе на прошлой неделе", "Timp la școală săptămâna trecută") to
                    timeFormat.time(previousWeek?.minutes ?: 0).takeIf { canCompareWeeks },
            )
        }
    }
}

@Composable
private fun HomeStudyOverview(result: HomeAnalyticsResult?, timeFormat: MeasureFormat) {
    val w = LocalWords.current
    val palette = MaterialTheme.colorScheme
    AnalyticsCard {
        AnalyticsHeading(w.t("Study at home", "Подготовка дома", "Studiu acasă"))
        val home = result?.summary
        if (home == null) {
            Text(
                if (result == null) w.t("Loading home study time…", "Загружается время подготовки…", "Se încarcă timpul de studiu acasă…")
                else w.t("Could not load home study time.", "Не удалось загрузить время подготовки дома.", "Timpul de studiu acasă nu s-a putut încărca."),
                style = MaterialTheme.typography.bodyMedium,
            )
            return@AnalyticsCard
        }
        val measured = home.measuredSessions
        val unknown = home.sessionsWithUnknownTime
        val coverageEnd = home.possiblyIncompleteThrough
        if (coverageEnd != null) {
            Text(w.t(
                "Smart Today history may be incomplete through $coverageEnd.",
                "История Smart Today до $coverageEnd включительно может быть неполной.",
                "Istoricul Smart Today până la $coverageEnd inclusiv poate fi incomplet.",
            ), style = MaterialTheme.typography.bodyMedium, color = palette.onSurfaceVariant)
        }
        if (measured == 0 && unknown == 0 && home.plannedMillis == 0L && home.manualAdjustmentMillis == 0L) {
            if (coverageEnd == null) Text(w.t("No recorded Smart Today sessions in this period.",
                "За этот период нет сохранённых сессий Smart Today.",
                "Nu există sesiuni Smart Today înregistrate pentru această perioadă."))
            return@AnalyticsCard
        }
        val measuredTotal = home.activeMillis + home.breakMillis
        val scale = maxOf(home.plannedMillis, measuredTotal).toChartSeconds()
        AnalyticsMetric(w.t("Planned time", "Запланировано", "Timp planificat"), timeFormat.measuredTime(home.plannedMillis))
        if (measured > 0) {
            VisualStudyTimeBar(home.plannedMillis.toChartSeconds(), scale, palette.secondary)
            AnalyticsMetric(w.t("Measured time including breaks", "Замерено с перерывами", "Timp măsurat cu pauze"), timeFormat.measuredTime(measuredTotal))
            VisualStudyTimeBar(measuredTotal.toChartSeconds(), scale, palette.primary)
            AnalyticsMetrics(
                w.t("Active study time", "Активное учебное время", "Timp activ de studiu") to timeFormat.measuredTime(home.activeMillis),
                w.t("Home breaks", "Перерывы дома", "Pauze acasă") to timeFormat.measuredTime(home.breakMillis),
            )
        } else {
            Text(w.t("No measured time yet.", "Пока нет замеров.", "Încă nu există timp măsurat."), style = MaterialTheme.typography.bodyMedium)
        }
        val adjustment = home.manualAdjustmentMillis
        if (adjustment != 0L) {
            AnalyticsMetric(
                w.t("Manual adjustment", "Ручная поправка", "Ajustare manuală"),
                (if (adjustment < 0) "−" else "+") + timeFormat.measuredTime(kotlin.math.abs(adjustment)),
            )
        }
        if (unknown > 0) {
            Text(
                w.t("Sessions without measured times · $unknown", "Сессий без замера времени · $unknown", "Sesiuni fără timp măsurat · $unknown"),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.onSurfaceVariant,
            )
        }
    }
}

private fun Long.toChartSeconds() = (this / 1000L).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

private fun MeasureFormat.measuredTime(millis: Long): String = if (millis in 1..59_999) {
    formatMeasures(Measure(millis.toChartSeconds().coerceAtLeast(1), MeasureUnit.SECOND))
} else {
    time((millis / 60_000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
}

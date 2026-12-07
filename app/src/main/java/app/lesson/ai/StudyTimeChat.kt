package app.lesson.ai

import app.lesson.data.HomeTimeSummary
import app.lesson.data.SchoolTimeSummary
import app.lesson.data.StudyAnalyticsRepository
import app.lesson.data.StudyPeriod
import app.lesson.ui.Words
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

internal enum class StudyTimeMetric { SCHOOL, MATH, BREAKS, HOMEWORK, BUSIEST_DAY, SUMMARY }

internal enum class StudyTimeChatPeriod(private val period: StudyPeriod, private val offset: Long = 0) {
    TODAY(StudyPeriod.DAY), YESTERDAY(StudyPeriod.DAY, -1), TOMORROW(StudyPeriod.DAY, 1),
    THIS_WEEK(StudyPeriod.WEEK), LAST_WEEK(StudyPeriod.WEEK, -1), NEXT_WEEK(StudyPeriod.WEEK, 1),
    THIS_MONTH(StudyPeriod.MONTH), LAST_MONTH(StudyPeriod.MONTH, -1), NEXT_MONTH(StudyPeriod.MONTH, 1);

    fun dates(today: LocalDate): ClosedRange<LocalDate> = period.dates(when (period) {
        StudyPeriod.WEEK -> today.plusWeeks(offset)
        StudyPeriod.MONTH -> today.plusMonths(offset)
        else -> today.plusDays(offset)
    })
}

internal data class StudyTimeChatRequest(
    val metric: StudyTimeMetric,
    val period: StudyTimeChatPeriod,
    val explain: Boolean = false,
    val chart: Boolean = false,
)

internal data class StudyTimeChatResult(val answer: String, val explanationInput: String?)

internal object StudyTimeChat {
    private val marks = Regex("\\p{M}+")
    private val whitespace = Regex("\\s+")
    private fun normalize(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(marks, "")
        .replace(whitespace, " ")
        .trim().trimEnd('?', '.', '!', ' ').trim()

    private val explanation = Regex("^(?:explain|объясни(?:те)?|explica(?:ti)?)[ ,:]+")
    private val periods = listOf(
        StudyTimeChatPeriod.YESTERDAY to "(?:yesterday|вчера|ieri)",
        StudyTimeChatPeriod.TODAY to "(?:today|сегодня|astazi|azi)",
        StudyTimeChatPeriod.TOMORROW to "(?:tomorrow|завтра|maine)",
        StudyTimeChatPeriod.LAST_WEEK to "(?:(?:for )?last week|за прошлую неделю|на прошлои неделе|(?:in |pe )?saptamana trecuta)",
        StudyTimeChatPeriod.NEXT_WEEK to "(?:(?:for )?next week|на следующую неделю|на следующеи неделе|(?:in |pe )?saptamana viitoare)",
        StudyTimeChatPeriod.THIS_WEEK to "(?:(?:for |in )?(?:a |this |the )?week|за (?:эту )?неделю|на этои неделе|(?:in |pe |intr-o )?saptamana(?: aceasta)?)",
        StudyTimeChatPeriod.LAST_MONTH to "(?:(?:for )?last month|за прошлыи месяц|в прошлом месяце|(?:in |pe )?luna trecuta)",
        StudyTimeChatPeriod.NEXT_MONTH to "(?:(?:for )?next month|на следующии месяц|в следующем месяце|(?:in |pe )?luna viitoare)",
        StudyTimeChatPeriod.THIS_MONTH to "(?:(?:for |in )?(?:a |this |the )?month|за (?:этот )?месяц|в этом месяце|(?:in |pe |intr-o )?luna(?: aceasta)?)",
    ).map { (period, suffix) -> period to Regex(" $suffix$") }

    private const val EN_TIME = "how (?:much time|many (?:hours|minutes))"
    private const val RU_TIME = "сколько (?:времени|часов|минут)"
    private const val RO_TIME = "(?:cat timp|cate (?:ore|minute))"
    private val metrics = mapOf(
        StudyTimeMetric.SCHOOL to Regex(
            "$EN_TIME (?:do i spend|am i|did i spend|will i spend) (?:at|in) school|" +
                "$RU_TIME (?:я (?:провожу|провел[а]?|буду проводить) )?в школе|" +
                "$RO_TIME (?:petrec|am petrecut|voi petrece|stau|sunt) la scoala",
        ),
        StudyTimeMetric.MATH to Regex(
            "$EN_TIME (?:(?:of )?math(?:ematics|s)?(?: do i have| did i have)?|do i have (?:of |for )?math(?:ematics|s)?)|" +
                "$RU_TIME (?:у меня )?математики(?: у меня)?|" +
                "$RO_TIME (?:de matematica (?:am|am avut)|am (?:la|de) matematica)",
        ),
        StudyTimeMetric.BREAKS to Regex(
            "$EN_TIME (?:(?:do i spend|did i spend|am i) on (?:school )?breaks|of school breaks do i have)|" +
                "$RU_TIME (?:(?:я (?:провожу |провел[а]? )?)?на переменах|школьных перемен)|" +
                "$RO_TIME (?:(?:petrec|am petrecut|stau) in pauze|am (?:in|de) pauze)",
        ),
        StudyTimeMetric.HOMEWORK to Regex(
            "how (?:much time|many (?:hours|minutes)|long) (?:did i spend|have i spent|do i spend) on (?:my )?homework|" +
                "сколько (?:времени |часов |минут )?я (?:потратил[а]?|трачу) на (?:домашку|домашнее задание|домашние задания)|" +
                "$RO_TIME (?:am petrecut|petrec|am lucrat|lucrez) (?:la teme|facand temele)",
        ),
        StudyTimeMetric.BUSIEST_DAY to Regex(
            "(?:what|which) (?:is my busiest (?:school )?day|(?:school )?day is (?:my |the )?busiest)|" +
                "какои день (?:у меня )?самыи загруженныи(?: в школе)?|" +
                "care (?:este )?(?:cea mai (?:aglomerata|incarcata) zi|zi(?:ua)? (?:mea |este )?cea mai (?:aglomerata|incarcata))",
        ),
        StudyTimeMetric.SUMMARY to Regex(
            "(?:show(?: me)? )?(?:(?:my |the )?(?:school |study |school time |study time )?(?:statistics|stats))|" +
                "(?:покажи(?:те)? )?статистику(?: (?:учебного|школьного) времени| учебы)?|" +
                "(?:arata(?:-mi)? )?statistic(?:a|ile)(?: (?:scolare|de studiu))?",
        ),
    )
    private val chart = Regex(
        "(?:show(?: me)? |покажи(?:те)? |arata(?:-mi)? )?" +
            "(?:a chart of (?:my )?(?:school|study)(?: time)?|(?:my )?(?:school|study) time chart|" +
            "график (?:учебного|школьного) времени|диаграмму (?:учебного|школьного) времени|" +
            "graficul (?:timpului de studiu|timpului la scoala))",
    )
    private val mathNames = setOf("math", "maths", "mathematics", "математика", "матем", "matematica")
    private val workload = Regex("(?:my |the )?(?:school |study )workload|(?:мою )?учебную нагрузку|volumul de (?:studiu|munca scolara)")

    fun parse(question: String): StudyTimeChatRequest? {
        val normalized = normalize(question)
        val explained = explanation.containsMatchIn(normalized)
        val query = normalized.replaceFirst(explanation, "")
        val date = periods.firstOrNull { (_, suffix) -> suffix.containsMatchIn(query) }
        val body = date?.second?.let { query.replace(it, "") } ?: query
        val wantsChart = chart.matches(body)
        val metric = if (wantsChart || (explained && workload.matches(body))) StudyTimeMetric.SUMMARY
            else metrics.entries.firstOrNull { (_, pattern) -> pattern.matches(body) }?.key ?: return null
        if (metric == StudyTimeMetric.SUMMARY && !wantsChart && date == null && !explained) return null
        return StudyTimeChatRequest(metric, date?.first ?: StudyTimeChatPeriod.THIS_WEEK, explained, wantsChart)
    }

    suspend fun run(
        request: StudyTimeChatRequest,
        repository: StudyAnalyticsRepository,
        now: LocalDateTime,
        w: Words,
    ): StudyTimeChatResult {
        val dates = request.period.dates(now.toLocalDate())
        val school = if (request.metric != StudyTimeMetric.HOMEWORK) repository.schoolTime(dates, now) else null
        val home = if (request.metric in setOf(StudyTimeMetric.HOMEWORK, StudyTimeMetric.SUMMARY)) repository.homeTime(dates) else null
        val answer = listOfNotNull(
            school?.let { report(request, dates, it, w) },
            home?.let { reportHome(it, w, dates.takeIf { school == null }) },
        ).joinToString("\n\n")
        val explainable = school?.days?.isNotEmpty() == true || (home?.measuredSessions ?: 0) > 0
        return StudyTimeChatResult(answer, if (request.explain && explainable) explanationInput(request, dates, school, home) else null)
    }

    fun report(request: StudyTimeChatRequest, dates: ClosedRange<LocalDate>, totals: SchoolTimeSummary, w: Words): String {
        val header = showDates(dates)
        val source = w.t("Calculated from the timetable", "Расчёт по расписанию", "Calcul pe baza orarului")
        val pastCoverage = totals.historicalDaysMissing.takeIf { it > 0 }?.let { days ->
            w.t("Past days without saved timetable data: $days. Totals cover available days.",
                "Прошлых дней без сохранённого расписания: $days. Итоги учитывают доступные дни.",
                "Zile trecute fără date de orar salvate: $days. Totalurile includ zilele disponibile.")
        }
        if (totals.days.isEmpty()) return listOfNotNull(
            "$header · $source",
            w.t("There are no saved timetable days in this period.",
                "За этот период нет сохранённых дней расписания.", "Nu există zile de orar salvate în această perioadă."),
            pastCoverage,
        ).joinToString("\n")
        val body = when (request.metric) {
            StudyTimeMetric.SCHOOL -> metric(w.t("Time at school", "Время в школе", "Timp la școală"), totals.schoolMinutes, w)
            StudyTimeMetric.MATH -> {
                val math = totals.subjects.filter { normalize(it.label) in mathNames }
                if (math.isEmpty()) w.t("No math lessons found in the available timetable.",
                    "В доступном расписании уроки математики не найдены.",
                    "În orarul disponibil nu apar lecții de matematică.")
                else metric(w.t("Math", "Математика", "Matematică"), math.sumOf { it.minutes }, w)
            }
            StudyTimeMetric.BREAKS -> metric(w.t("School breaks", "Школьные перемены", "Pauze școlare"), totals.breakMinutes, w)
            StudyTimeMetric.BUSIEST_DAY -> {
                val longest = totals.busiestDay
                if (longest == null) w.t("No school days found in the available timetable.",
                    "В доступном расписании нет дней с уроками.", "În orarul disponibil nu apar zile cu lecții.")
                else {
                    val datesWithMostTime = totals.days.filter { it.lessonCount > 0 && it.schoolMinutes == longest.schoolMinutes }
                        .joinToString { it.date.toString() }
                    "${w.t("Longest school day(s)", "Самые длинные учебные дни", "Cele mai lungi zile de școală")}: " +
                        "$datesWithMostTime · ${duration(longest.schoolMinutes, w)}"
                }
            }
            StudyTimeMetric.SUMMARY -> summary(request.chart, totals, w)
            StudyTimeMetric.HOMEWORK -> error("Homework uses recorded sessions")
        }
        return listOfNotNull("$header · $source", body, pastCoverage).joinToString("\n")
    }

    fun reportHome(totals: HomeTimeSummary, w: Words, dates: ClosedRange<LocalDate>? = null): String {
        val heading = w.t("Recorded Smart Today sessions", "Записанные сессии Smart Today", "Sesiuni Smart Today înregistrate")
        val body = if (totals.measuredSessions == 0) w.t(
            "Measured homework time is unavailable for this period.",
            "За этот период нет замеров времени на домашнюю работу.",
            "Timpul măsurat pentru teme nu este disponibil în această perioadă.",
        ) else listOf(
            w.t("Active study time", "Активная подготовка", "Timp de studiu activ") + ": " + measuredDuration(totals.activeMillis, w),
            w.t("Home study breaks", "Перерывы дома", "Pauze de studiu acasă") + ": " + measuredDuration(totals.breakMillis, w),
        ).joinToString("\n")
        val adjustments = totals.manualAdjustmentMillis.takeIf { it != 0L }?.let { milliseconds ->
            val sign = if (milliseconds < 0L) "−" else "+"
            w.t("Manual adjustment", "Ручная поправка", "Ajustare manuală") +
                ": $sign${measuredDuration(kotlin.math.abs(milliseconds), w)}"
        }
        val gaps = totals.sessionsWithUnknownTime.takeIf { it > 0 }?.let { count ->
            w.t("Sessions with unknown or incomplete timing: $count.",
                "Сессий с неизвестным или неполным временем: $count.",
                "Sesiuni cu durată necunoscută sau incompletă: $count.")
        }
        val coverage = totals.possiblyIncompleteThrough?.let { end ->
            w.t("Smart Today history may be incomplete through $end.",
                "История Smart Today до $end включительно может быть неполной.",
                "Istoricul Smart Today până la $end inclusiv poate fi incomplet.")
        }
        return listOfNotNull(dates?.let { "${showDates(it)} · $heading" } ?: heading, body, adjustments, gaps, coverage)
            .joinToString("\n")
    }

    fun explanationInput(
        request: StudyTimeChatRequest,
        dates: ClosedRange<LocalDate>,
        school: SchoolTimeSummary?,
        home: HomeTimeSummary? = null,
    ): String =
        buildString {
            appendLine("Explain the recorded workload qualitatively. The app displays all numbers.")
            appendLine("requestedMetric=${request.metric}; period=${dates.start}..${dates.endInclusive}")
            if (school != null) {
                appendLine("knownScheduleDays=${school.days.size}; unknownPastSchoolDays=${school.historicalDaysMissing}")
                if (school.days.isNotEmpty()) {
                    appendLine("scheduledSchoolMinutes=${school.schoolMinutes}; lessonMinutes=${school.lessonMinutes}; schoolBreakMinutes=${school.breakMinutes}; windowMinutes=${school.windowMinutes}")
                    appendLine("extraMinutesOutsideSchool=${school.extraMinutes}; daysWithLessons=${school.schoolDays}")
                    school.busiestDay?.let { busiest ->
                        val tied = school.days.count { it.lessonCount > 0 && it.schoolMinutes == busiest.schoolMinutes }
                        if (tied == 1) appendLine("busiestKnownDay=${busiest.date.dayOfWeek.name}; busiestKnownDayMinutes=${busiest.schoolMinutes}")
                        else appendLine("tiedBusiestKnownDays=$tied; busiestKnownDayMinutes=${busiest.schoolMinutes}")
                    }
                }
                if (request.metric == StudyTimeMetric.MATH) {
                    val math = school.subjects.filter { normalize(it.label) in mathNames }
                    if (math.isNotEmpty()) appendLine("scheduledMathMinutes=${math.sumOf { it.minutes }}")
                }
            }
            if (home != null) {
                if (home.measuredSessions > 0) {
                    appendLine("recordedHomeActiveMillis=${home.activeMillis}; recordedHomeBreakMillis=${home.breakMillis}")
                }
                appendLine("measuredHomeSessions=${home.measuredSessions}; homeSessionsWithUnknownTime=${home.sessionsWithUnknownTime}")
                home.possiblyIncompleteThrough?.let { appendLine("homeHistoryPossiblyIncompleteThrough=$it") }
            }
        }

    private fun showDates(dates: ClosedRange<LocalDate>) = if (dates.start == dates.endInclusive) dates.start.toString()
        else "${dates.start} – ${dates.endInclusive}"

    private fun measuredDuration(milliseconds: Long, w: Words): String = when (milliseconds) {
        0L -> duration(0, w)
        in 1L..999L -> w.t("< 1 s", "< 1 с", "< 1 s")
        in 1000L..59_999L -> "${milliseconds / 1000L} ${w.t("s", "с", "s")}"
        else -> duration((milliseconds / 60_000L).toInt(), w)
    }

    private fun summary(chart: Boolean, totals: SchoolTimeSummary, w: Words): String {
        val parts = listOf(
            w.t("Lessons", "Уроки", "Lecții") to totals.lessonMinutes,
            w.t("School breaks", "Школьные перемены", "Pauze școlare") to totals.breakMinutes,
            w.t("Gaps from cancellations", "Окна из-за отмен", "Ferestre din anulări") to totals.windowMinutes,
        )
        val school = metric(w.t("Time at school", "Время в школе", "Timp la școală"), totals.schoolMinutes, w)
        val extra = metric(w.t("Extra classes outside that time", "Допзанятия сверх этого времени", "Cursuri suplimentare în afara acestui interval"),
            totals.extraMinutes, w)
        if (!chart || totals.schoolMinutes == 0) {
            return listOf(school, parts.joinToString("\n") { (label, minutes) -> metric(label, minutes, w) }, extra).joinToString("\n")
        }
        return buildString {
            appendLine(school)
            appendLine(extra)
            appendLine()
            appendLine("| ${w.t("School time by category", "Распределение школьного времени", "Distribuția timpului la școală")} | ${w.t("Minutes", "Минуты", "Minute")} |")
            appendLine("| --- | ---: |")
            parts.forEach { (label, minutes) -> appendLine("| $label | $minutes |") }
        }.trimEnd()
    }

    private fun metric(label: String, minutes: Int, w: Words) = "$label: ${duration(minutes, w)}"

    private fun duration(minutes: Int, w: Words): String {
        val h = w.t("h", "ч", "h")
        val m = w.t("min", "мин", "min")
        return if (minutes < 60) "$minutes $m" else "${minutes / 60} $h ${minutes % 60} $m"
    }
}

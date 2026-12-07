package app.lesson.ai

import app.lesson.data.HomeTimeSummary
import app.lesson.data.SchoolDayTime
import app.lesson.data.SchoolTimeSummary
import app.lesson.data.SubjectStudyTime
import app.lesson.ui.Words
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyTimeChatTest {
    @Test fun recognizesPersonalTimeQuestionsInAllThreeLanguages() {
        val cases = mapOf(
            StudyTimeMetric.SCHOOL to listOf("How much time do I spend at school?", "Сколько времени я провожу в школе?", "Cât timp petrec la școală?"),
            StudyTimeMetric.MATH to listOf("How many hours of math do I have this week?", "Сколько часов у меня математики за неделю?", "Câte ore de matematică am pe săptămână?"),
            StudyTimeMetric.BREAKS to listOf("How much time do I spend on school breaks?", "Сколько времени я на переменах?", "Cât timp petrec în pauze?"),
            StudyTimeMetric.HOMEWORK to listOf("How long did I spend on homework?", "Сколько я потратил на домашку?", "Cât timp am petrecut la teme?"),
            StudyTimeMetric.BUSIEST_DAY to listOf("Which day is my busiest?", "Какой день самый загруженный?", "Care este ziua mea cea mai încărcată?"),
            StudyTimeMetric.SUMMARY to listOf("Show statistics for the month", "Покажи статистику за месяц", "Arată statisticile pe lună"),
        )
        cases.forEach { (metric, questions) ->
            for (question in questions) assertEquals(question, metric, StudyTimeChat.parse(question)?.metric)
        }
        assertEquals(StudyTimeChatPeriod.THIS_MONTH, StudyTimeChat.parse("Покажи статистику за месяц")?.period)
    }

    @Test fun requestsExplanationExplicitlyAndDoesNotInterceptTutoring() {
        assertEquals(
            StudyTimeChatRequest(StudyTimeMetric.SUMMARY, StudyTimeChatPeriod.LAST_WEEK, explain = true),
            StudyTimeChat.parse("Объясни учебную нагрузку за прошлую неделю"),
        )
        assertEquals(
            StudyTimeChatRequest(StudyTimeMetric.SUMMARY, StudyTimeChatPeriod.THIS_MONTH, chart = true),
            StudyTimeChat.parse("Show my study time chart this month"),
        )
        for (question in listOf("Explain school breaks in Finland", "Show a graph of x²",
            "Сколько часов в неделе?", "Что такое статистика?", "Ajută-mă la teme")) {
            assertNull(question, StudyTimeChat.parse(question))
        }
    }

    @Test fun boundsPeriodsToCalendarDaysWeeksAndMonths() {
        val today = LocalDate.of(2026, 1, 1)
        val lastWeek = StudyTimeChatPeriod.LAST_WEEK.dates(today)
        assertEquals(LocalDate.of(2025, 12, 22), lastWeek.start)
        assertEquals(LocalDate.of(2025, 12, 28), lastWeek.endInclusive)
        val nextMonth = StudyTimeChatPeriod.NEXT_MONTH.dates(today)
        assertEquals(LocalDate.of(2026, 2, 1), nextMonth.start)
        assertEquals(LocalDate.of(2026, 2, 28), nextMonth.endInclusive)
    }

    @Test fun keepsUnknownSchoolDaysOutOfTotalsAndChart() {
        val unknown = SchoolTimeSummary(emptyList(), 7, 1)
        val report = StudyTimeChat.report(request(StudyTimeMetric.SCHOOL), dates, unknown, words)
        assertTrue(report.contains("no saved timetable days"))
        assertFalse(report.contains("0 min"))
        val partial = SchoolTimeSummary(listOf(day), historicalDaysMissing = 2, weeksInPeriod = 1)
        val math = StudyTimeChat.report(request(StudyTimeMetric.MATH), dates, partial, words)
        assertTrue(math.contains("Math: 45 min"))
        assertTrue(math.contains("Past days without saved timetable data: 2"))
        val chartAnswer = StudyTimeChat.report(request(StudyTimeMetric.SUMMARY).copy(chart = true), dates, partial, words)
        val plot = AiVisualizationParser.parse(chartAnswer)
        assertEquals(listOf(90.0, 10.0, 20.0), plot?.bars?.map(VisualBar::value))
        assertTrue(chartAnswer.contains("Time at school: 2 h 0 min"))
        assertTrue(chartAnswer.contains("Extra classes outside that time: 45 min"))
    }

    @Test fun reportsMeasuredHomeTimeAndBreaksSeparatelyFromAdjustmentsAndPlans() {
        val unmeasured = HomeTimeSummary(0, 0, 125 * 60_000L, 0, 0, 1, emptyMap())
        val unknown = StudyTimeChat.reportHome(unmeasured, words, dates)
        assertTrue(unknown.contains("Measured homework time is unavailable"))
        assertFalse(unknown.contains("2 h 5 min"))
        val recorded = unmeasured.copy(activeMillis = 65 * 60_000L, breakMillis = 8 * 60_000L,
            manualAdjustmentMillis = -30_000, measuredSessions = 1)
        val report = StudyTimeChat.reportHome(recorded, words, dates)
        assertTrue(report.contains("Active study time: 1 h 5 min"))
        assertTrue(report.contains("Home study breaks: 8 min"))
        assertTrue(report.contains("Manual adjustment: −30 s"))
        assertTrue(report.contains("Sessions with unknown or incomplete timing: 1"))
    }

    @Test fun sendsOnlyKnownAggregateDurations() {
        val school = SchoolTimeSummary(listOf(day), historicalDaysMissing = 2, weeksInPeriod = 1)
        val input = StudyTimeChat.explanationInput(request(StudyTimeMetric.MATH), dates, school)
        assertTrue(input.contains("scheduledMathMinutes=45"))
        assertTrue(input.contains("unknownPastSchoolDays=2"))
        assertFalse(input.contains("Matematică"))
        val missing = StudyTimeChat.explanationInput(request(StudyTimeMetric.SUMMARY), dates,
            SchoolTimeSummary(emptyList(), historicalDaysMissing = 7, weeksInPeriod = 1))
        assertTrue(missing.contains("knownScheduleDays=0"))
        assertFalse(missing.contains("scheduledSchoolMinutes="))
    }

    private fun request(metric: StudyTimeMetric) = StudyTimeChatRequest(metric, StudyTimeChatPeriod.THIS_WEEK)

    private val words = Words("en")
    private val date = LocalDate.of(2026, 12, 2)
    private val dates = StudyTimeChatPeriod.THIS_WEEK.dates(date)
    private val day = SchoolDayTime(date, 90, 10, 20, 45, 120, 2, 1,
        listOf(SubjectStudyTime(1, "Matematică", 45, 1), SubjectStudyTime(2, "Physics", 45, 1)))
}

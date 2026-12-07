package app.lesson.ai

import app.lesson.data.SubjectEntity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SmartTodayTest {
    private val work = SmartCandidate("homework:3", SmartKind.HOMEWORK, "Algebra", "Due tomorrow", minMinutes = 4)
    private val cards = SmartCandidate("card:5", SmartKind.CARDS, "Prime numbers")
    private val facts = listOf(work, cards)

    @Test fun addedSubjectHasAStandaloneStudyStepWithOrWithoutHomework() {
        val math = SubjectEntity(7, "Математика")
        val draft = SmartPlanDraft().addStudySubject(math, math.name)
        val empty = SmartTodayState(subjects = listOf(math), ready = true)
        val independent = buildSmartPlanEditor(empty, draft, "General study").plan!!
        assertEquals(listOf(SmartKind.MANUAL), independent.steps.map { it.kind })
        assertEquals(7L, independent.steps.single().subjectId)
        assertEquals(15, independent.steps.single().minutes)
        val homework = work.copy(subjectId = math.id)
        val state = empty.copy(candidates = listOf(homework), catalog = listOf(homework))
        val edited = buildSmartPlanEditor(state, draft.addStudySubject(math, math.name), "General study").plan!!
        assertEquals(listOf(SmartKind.MANUAL, SmartKind.HOMEWORK), edited.steps.map { it.kind })
        assertTrue(SmartTodayRules.startable(edited, state.catalog, state.subjects))
    }

    @Test fun accountsForLessonsAndHandlesUnknownTimetable() {
        val busy = listOf(600 to 645, 660 to 705)
        assertEquals(0, SmartTodayRules.availableMinutes(600, 0, busy))
        assertEquals(14, SmartTodayRules.availableMinutes(645, 10, busy))
        assertNull(SmartTodayRules.availableMinutes(700, 0, emptyList()))
    }

    @Test fun localPlanFitsBudgetWithoutDuplicatesOrImaginaryActions() {
        val plan = SmartTodayRules.local(listOf(work, work, cards), 5, "test", light = false)!!
        assertFalse(plan.isAi)
        assertTrue(SmartTodayRules.valid(plan, facts, 5))
        assertEquals(plan.steps.size, plan.steps.distinctBy { it.targetId }.size)
        assertNull(SmartTodayRules.local(emptyList(), 15, "empty", light = true))
        assertNull(SmartTodayRules.local(facts, 0, "busy", light = false))
    }

    @Test fun rejectsInventedDuplicateAndOverBudgetModelSteps() {
        fun plan(vararg steps: String): SmartPlan {
            val raw = """{"blocks":[{"kind":"PARAGRAPH","text":"Start with review, then apply it."},${steps.joinToString()}]}"""
            val result = AiResponseValidator.parse(raw, AiPromptRegistry[AiMode.SMART_TODAY], emptyList())
            return SmartTodayRules.aiPlan(result, facts, 10, "key")
        }
        fun step(id: String, minutes: String) = """{"kind":"PLAN_STEP","targetId":"$id","minutes":$minutes,"goal":"Practise"}"""
        assertEquals(listOf(cards.id, work.id), plan(step(cards.id, "2"), step(work.id, "6")).steps.map { it.targetId })
        listOf(
            arrayOf(step("homework:404", "5")), arrayOf(step(cards.id, "2"), step(cards.id, "2")),
            arrayOf(step(cards.id, "5"), step(work.id, "7")), arrayOf(step(work.id, "1")),
            arrayOf(step(work.id, "\"5\"")),
        ).forEach { assertTrue(runCatching { plan(*it) }.isFailure) }
    }

    @Test fun fingerprintChangesWhenEducationalFactsOrBudgetChange() {
        fun key(budget: Int, selected: List<SmartCandidate>) =
            SmartTodayRules.fingerprint(SmartTodayRules.input(SmartOptions(), budget, selected), "2026-12-04|en")
        assertEquals(key(10, facts), key(10, facts.map { it.copy(revision = 20) }))
        assertNotEquals(key(10, facts), key(5, facts))
        assertNotEquals(key(10, facts), key(10, listOf(work.copy(detail = "Overdue"), cards)))
    }

    @Test fun savesActiveAndCompletedSessionsWithoutExtendingTime() {
        val plan = SmartTodayRules.local(listOf(cards), 10, "key", light = true)!!
        val run = SmartRun(plan, 181_000L, startedAt = 1_000L)
        val finished = SmartTodayRules.advance(run, SmartOutcome.CORRECT)!!
        assertTrue(finished.finished)
        assertEquals(run.expiresAt, finished.expiresAt)
        assertNull(SmartTodayRules.advance(finished, SmartOutcome.DONE))
        val state = SmartTodayState(run = run, history = listOf(finished), hidden = true, snoozedUntil = 66_000)
        val restored = SmartTodayCodec.decode(SmartTodayCodec.encode(state, plan))
        assertEquals(run, restored.run)
        assertEquals(plan, restored.plan)
        assertEquals(listOf(finished), restored.history)
        assertTrue(restored.hidden)
        assertEquals(66_000L, restored.snoozedUntil)
        assertEquals(SmartTimingStatus.INTERRUPTED, restored.run?.timingStatus)
        assertNull(restored.history.single().timing)
    }

    @Test fun tracksActiveIntervalsAndBreaksForEachStep() {
        val start = SmartClockReading(10_000, 1_000, 9)
        val initial = SmartRunTiming(open = SmartOpenInterval(0, SmartIntervalKind.ACTIVE, start))
        val paused = initial.transition(0, SmartIntervalKind.BREAK, SmartClockReading(20_000, 11_000, 9))
        val resumed = paused.transition(0, SmartIntervalKind.ACTIVE, SmartClockReading(25_000, 16_000, 9))
        val next = resumed.transition(1, SmartIntervalKind.ACTIVE, SmartClockReading(30_000, 21_000, 9))
        val finished = next.transition(2, null, SmartClockReading(39_000, 30_000, 9))

        assertEquals(15_000L, finished.activeMillis(0))
        assertEquals(9_000L, finished.activeMillis(1))
        assertEquals(listOf(SmartTimeInterval(0, SmartIntervalKind.BREAK, 20_000, 25_000, 5_000)),
            finished.intervals.filter { it.kind == SmartIntervalKind.BREAK })
        assertTrue(finished.intervals.all { it.hasReliableWallTime })
        assertNull(finished.open)
    }

    @Test fun sameBootRestoresProgressAndIgnoresWallClockChanges() {
        val start = SmartClockReading(10_000, 1_000, 9)
        val timing = SmartRunTiming(open = SmartOpenInterval(0, SmartIntervalKind.ACTIVE, start))
        val reopened = SmartClockReading(900_000, 31_000, 9)
        assertEquals(timing, timing.restore(reopened))
        val finished = timing.restore(reopened).transition(0, null, reopened)
        assertEquals(30_000L, finished.activeMillis(0))
        assertFalse(finished.intervals.single().hasReliableWallTime)
    }

    @Test fun rebootClosesAtTheDurableCheckpointAndRetainsConfirmedStudyTime() {
        val start = SmartClockReading(10_000, 1_000, 9)
        val lastCheckpoint = SmartClockReading(24_000, 15_000, 9)
        val timing = SmartRunTiming(open = SmartOpenInterval(0, SmartIntervalKind.ACTIVE, start))
            .checkpoint(lastCheckpoint)
        val afterReboot = SmartClockReading(90_000, 20_000, 10)
        val restored = timing.restore(afterReboot)
        assertNull(restored.open)
        assertEquals(14_000L, restored.activeMillis(0))
        assertEquals(lastCheckpoint.wallTimeMillis, restored.intervals.single().endedAtMillis)
        assertEquals(restored, timing.restore(afterReboot.copy(bootCount = null)))
        val resumed = restored.transition(0, SmartIntervalKind.ACTIVE, afterReboot)
        val finished = resumed.transition(1, null, SmartClockReading(96_000, 26_000, 10))
        assertEquals(20_000L, finished.activeMillis(0))
    }

    @Test fun persistsTimingAndPlanChangesWithOriginalTimeAndSource() {
        val start = SmartClockReading(10_000, 1_000, 9)
        val at = SmartClockReading(20_000, 11_000, 9)
        val plan = SmartTodayRules.local(listOf(work), 5, "key", light = false)!!
        val trackedPlan = plan.copy(steps = plan.steps.map {
            it.copy(subjectId = 7, title = work.title, adjustedMinutes = 8)
        })
        val timing = SmartRunTiming(open = SmartOpenInterval(0, SmartIntervalKind.ACTIVE, start))
        val paused = timing.transition(0, SmartIntervalKind.BREAK, at)
        val run = SmartRun(trackedPlan, 310_000, startedAt = start.wallTimeMillis, timing = paused)
        val finished = run.copy(
            finished = true, position = 1, outcomes = listOf(SmartOutcome.DONE),
            timing = paused.transition(1, null, SmartClockReading(24_000, 15_000, 9))
                .copy(correctionsMillis = mapOf(0 to 60_000L)),
        )

        val restored = SmartTodayCodec.decode(SmartTodayCodec.encode(SmartTodayState(run = run, history = listOf(finished)), plan))
        assertEquals(run, restored.run)
        assertEquals(SmartTimingStatus.PAUSED, restored.run?.timingStatus)
        assertEquals(finished, restored.history.single())
        assertEquals(5, restored.history.single().plan.steps.single().minutes)
        assertEquals(8, restored.history.single().plan.steps.single().plannedMinutes)
        assertEquals(60_000L, restored.history.single().timing?.activeMillis(0))
        assertEquals(10_000L, restored.history.single().timing?.intervals?.first()?.durationMillis)
    }

    @Test fun preservesEditedSubjectsAndBreakAndCountsOnlyConfirmedHomework() {
        val workStep = SmartStep("homework:3", 17, "", title = "Exercises 215, 216",
            kind = SmartKind.HOMEWORK, subjectName = "Mathematics")
        val rest = SmartStep("break:lunch", 4, "", kind = SmartKind.BREAK)
        val next = SmartStep("manual:words", 11, "", title = "Review words", kind = SmartKind.MANUAL, subjectName = "English")
        val plan = SmartPlan("", listOf(workStep, rest, next), false, 32, "draft")
        assertTrue(SmartTodayRules.startable(plan, listOf(work), emptyList()))
        assertFalse(SmartTodayRules.startable(plan.copy(steps = listOf(workStep.copy(targetId = "homework:99"))),
            listOf(work), emptyList()))
        val timing = SmartRunTiming(intervals = listOf(
            SmartTimeInterval(0, SmartIntervalKind.ACTIVE, 2_000L, 57_000L, 55_000L),
            SmartTimeInterval(1, SmartIntervalKind.BREAK, 57_000L, 68_000L, 11_000L),
        ))
        val run = SmartRun(plan, 1_922_000, 2, listOf(SmartOutcome.PARTIAL, SmartOutcome.DONE),
            finished = true, startedAt = 2_000, timing = timing)
            .withEvent(SmartStudyEvent("h:3:partial", SmartEventKind.HOMEWORK_PARTIAL, "215", 0, 3))
            .withEvent(SmartStudyEvent("q:one", SmartEventKind.QUIZ_COMPLETED, "Fractions", 0, count = 2, correct = 1))
        val report = run.facts()
        assertEquals(2, report.subjectCount)
        assertEquals(0, report.completedHomework)
        assertEquals(1, report.partialHomework)
        assertEquals(55_000L, report.activeMillis)
        assertEquals(11_000L, report.breakMillis)
        assertEquals(1, report.quizzes)
        assertEquals("partial", report.homework.single().status)
        assertEquals(1, studyMemory(listOf(run)).getJSONObject(0).getJSONArray("confirmedErrors").length())
        val encoded = SmartTodayCodec.encode(SmartTodayState(run = run, history = listOf(run), useStudyMemory = false), null)
        val saved = SmartTodayCodec.decode(encoded)
        assertEquals(run, saved.run)
        assertEquals(listOf(run), saved.history)
        assertFalse(saved.useStudyMemory)
    }

    @Test fun distinguishesHomeworkCommandsFromOrdinaryStudyQuestions() {
        assertTrue(isSmartHomeworkCommand("Оказывается, нам ещё задали номер 218"))
        assertTrue(isSmartHomeworkCommand("Мы закончили номера 215 и 216"))
        assertTrue(isSmartHomeworkCommand("Am rezolvat exercițiul 218"))
        assertTrue(isSmartHomeworkCommand("We finished exercises 1 and 2"))
        assertFalse(isSmartHomeworkCommand("Объясни, как раскрывать скобки"))
    }
}

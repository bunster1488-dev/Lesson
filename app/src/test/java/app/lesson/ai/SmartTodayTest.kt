package app.lesson.ai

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
    }
}

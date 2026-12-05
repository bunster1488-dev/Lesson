package app.lesson.ai

import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsCardEntity
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal enum class SmartKind { HOMEWORK, EXAM, CARDS, MISTAKES, PRACTICE, EXPLAIN }
internal enum class SmartOutcome { DONE, CORRECT, INCORRECT, PARTIAL, PENDING, UNAVAILABLE, SKIPPED }
internal data class SmartOptions(val minutes: Int = 15, val subjectId: Long? = null, val light: Boolean = false)
internal data class SmartCandidate(
    val id: String, val kind: SmartKind, val title: String, val detail: String = "", val subjectId: Long? = null,
    val minMinutes: Int = 1, val block: AiBlock? = null, val card: LessCardsCardEntity? = null,
    val revision: Int? = null,
    val instructions: String = "",
)
internal data class SmartStep(val targetId: String, val minutes: Int, val goal: String)
internal data class SmartPlan(val reason: String, val steps: List<SmartStep>, val isAi: Boolean, val budget: Int, val fingerprint: String)
internal data class SmartRun(
    val plan: SmartPlan, val expiresAt: Long, val position: Int = 0, val outcomes: List<SmartOutcome> = emptyList(),
    val finished: Boolean = false, val startedAt: Long, val exercise: AiBlock? = null,
    val exerciseOutcome: SmartOutcome? = null, val extraOutcomes: List<SmartOutcome> = emptyList(),
)
internal data class SmartTodayState(
    val options: SmartOptions = SmartOptions(), val subjects: List<SubjectEntity> = emptyList(), val freeMinutes: Int? = null,
    val candidates: List<SmartCandidate> = emptyList(), val plan: SmartPlan? = null, val run: SmartRun? = null,
    val history: List<SmartRun> = emptyList(), val hidden: Boolean = false, val snoozedUntil: Long = 0,
    val working: Boolean = false, val ready: Boolean = false,
) {
    val budget get() = minOf(options.minutes, freeMinutes ?: options.minutes)
}

internal object SmartTodayRules {
    fun availableMinutes(minute: Int, seconds: Int, busy: List<Pair<Int, Int>>): Int? {
        if (busy.any { (start, end) -> minute >= start && minute < end }) return 0
        val next = busy.asSequence().map { it.first }.filter { it > minute }.minOrNull() ?: return null
        return (next - minute - if (seconds > 0) 1 else 0).coerceAtLeast(0)
    }

    fun input(options: SmartOptions, budget: Int, candidates: List<SmartCandidate>) = JSONObject()
        .put("minutes", budget).put("light", options.light)
        .put("actions", JSONArray(candidates.take(12).map {
            JSONObject().put("id", it.id).put("type", it.kind.name).put("title", it.title.take(95))
                .put("fact", it.detail.take(180)).put("minimumMinutes", it.minMinutes)
        })).toString()

    fun fingerprint(data: String, scope: String): String = MessageDigest.getInstance("SHA-256")
        .digest("${AiPromptRegistry[AiMode.SMART_TODAY].version}|$scope|$data".toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun aiPlan(result: AiStructuredResult, candidates: List<SmartCandidate>, budget: Int, key: String): SmartPlan {
        require(result.proposals.isEmpty() && result.blocks.all { it.kind in setOf(AiBlockKind.PLAN_STEP, AiBlockKind.PARAGRAPH) })
        val reason = result.blocks.filter { it.kind == AiBlockKind.PARAGRAPH }.single().content as AiBlockContent.Text
        val steps = result.blocks.mapNotNull {
            (it.content as? AiBlockContent.PlanStep)?.let { step -> SmartStep(step.targetId, step.minutes, step.goal) }
        }
        val plan = SmartPlan(reason.text, steps, true, budget, key)
        require(valid(plan, candidates, budget))
        return plan
    }

    fun valid(plan: SmartPlan, candidates: List<SmartCandidate>, budget: Int): Boolean {
        val allowed = candidates.associateBy { it.id }
        return budget in 1..120 && plan.steps.size in 1..6 &&
            plan.steps.distinctBy { it.targetId }.size == plan.steps.size &&
            plan.steps.all { it.minutes in (allowed[it.targetId]?.minMinutes ?: 121)..budget } &&
            plan.steps.sumOf { it.minutes } <= budget
    }

    fun local(candidates: List<SmartCandidate>, budget: Int, key: String, light: Boolean): SmartPlan? {
        var remaining = budget
        val steps = mutableListOf<SmartStep>()
        val unique = candidates.distinctBy { it.id }
        val ordered = unique.distinctBy { it.kind } + unique
        for (candidate in ordered) {
            if (steps.size >= if (light) 2 else 5) break
            if (candidate.minMinutes > remaining || steps.any { it.targetId == candidate.id }) continue
            val minutes = minOf(remaining, maxOf(candidate.minMinutes, if (light) 3 else 5))
            steps += SmartStep(candidate.id, minutes, "")
            remaining -= minutes
        }
        return if (steps.isEmpty()) null else SmartPlan("", steps, false, budget, key)
    }

    fun advance(run: SmartRun, outcome: SmartOutcome): SmartRun? {
        if (run.finished || run.position !in run.plan.steps.indices) return null
        return run.copy(position = run.position + 1, outcomes = run.outcomes + outcome,
            finished = run.position + 1 >= run.plan.steps.size, exercise = null, exerciseOutcome = null)
    }
}

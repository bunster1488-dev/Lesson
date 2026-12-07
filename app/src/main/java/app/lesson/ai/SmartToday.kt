package app.lesson.ai

import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsCardEntity
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal enum class SmartKind { HOMEWORK, EXAM, CARDS, MISTAKES, PRACTICE, EXPLAIN, MANUAL, BREAK }
internal enum class SmartOutcome { DONE, CORRECT, INCORRECT, PARTIAL, PENDING, UNAVAILABLE, SKIPPED }
internal enum class SmartEventKind { HOMEWORK_ADDED, HOMEWORK_UPDATED, HOMEWORK_PARTIAL, HOMEWORK_COMPLETED, CARDS_SAVED, QUIZ_COMPLETED }
internal data class SmartStudyEvent(
    val id: String, val kind: SmartEventKind, val title: String, val stepIndex: Int,
    val objectId: Long? = null, val count: Int = 1, val correct: Int? = null,
)
internal data class SmartReport(val summary: String, val recommendations: List<String>)
internal data class SmartOptions(val minutes: Int = 15, val subjectId: Long? = null, val light: Boolean = false)
internal data class SmartCandidate(
    val id: String, val kind: SmartKind, val title: String, val detail: String = "", val subjectId: Long? = null,
    val minMinutes: Int = 1, val block: AiBlock? = null, val card: LessCardsCardEntity? = null,
    val revision: Int? = null,
    val instructions: String = "",
    val subjectName: String? = null,
    val dueEpochDay: Long? = null,
    val importance: Int? = null,
)
internal data class SmartStep(
    val targetId: String, val minutes: Int, val goal: String,
    val subjectId: Long? = null, val title: String? = null, val adjustedMinutes: Int? = null,
    val kind: SmartKind? = null, val detail: String? = null, val subjectName: String? = null,
) {
    val plannedMinutes: Int get() = adjustedMinutes ?: minutes
}
internal data class SmartPlan(val reason: String, val steps: List<SmartStep>, val isAi: Boolean, val budget: Int, val fingerprint: String)
internal data class SmartRun(
    val plan: SmartPlan, val expiresAt: Long, val position: Int = 0, val outcomes: List<SmartOutcome> = emptyList(),
    val finished: Boolean = false, val startedAt: Long, val exercise: AiBlock? = null,
    val exerciseOutcome: SmartOutcome? = null, val extraOutcomes: List<SmartOutcome> = emptyList(),
    val timing: SmartRunTiming? = null,
    val awaitingNext: Boolean = false,
    val events: List<SmartStudyEvent> = emptyList(),
    val report: SmartReport? = null,
    val learningNote: String = "",
) {
    val step: SmartStep? get() = plan.steps.getOrNull(position)
    val plannedBreak: Boolean get() = step?.kind == SmartKind.BREAK
    val timingStatus: SmartTimingStatus
        get() = when {
            finished -> SmartTimingStatus.COMPLETED
            timing?.open?.kind == SmartIntervalKind.ACTIVE -> SmartTimingStatus.ACTIVE
            timing?.open?.kind == SmartIntervalKind.BREAK -> SmartTimingStatus.PAUSED
            else -> SmartTimingStatus.INTERRUPTED
        }
}
internal data class SmartTodayState(
    val options: SmartOptions = SmartOptions(), val subjects: List<SubjectEntity> = emptyList(), val freeMinutes: Int? = null,
    val candidates: List<SmartCandidate> = emptyList(), val plan: SmartPlan? = null, val run: SmartRun? = null,
    val history: List<SmartRun> = emptyList(), val hidden: Boolean = false, val snoozedUntil: Long = 0,
    val working: Boolean = false, val ready: Boolean = false,
    val catalog: List<SmartCandidate> = emptyList(), val useStudyMemory: Boolean = true,
) {
    val budget get() = minOf(options.minutes, freeMinutes ?: options.minutes)
}

internal object SmartTodayRules {
    const val MAX_STEPS = 40
    const val MAX_STEP_MINUTES = 180
    const val MAX_PLAN_MINUTES = 600
    const val MAX_EVENTS = 200

    fun availableMinutes(minute: Int, seconds: Int, busy: List<Pair<Int, Int>>): Int? {
        if (busy.any { (start, end) -> minute >= start && minute < end }) return 0
        val next = busy.asSequence().map { it.first }.filter { it > minute }.minOrNull() ?: return null
        return (next - minute - if (seconds > 0) 1 else 0).coerceAtLeast(0)
    }

    fun input(
        options: SmartOptions, budget: Int, candidates: List<SmartCandidate>,
        schedule: JSONObject? = null, history: JSONArray? = null,
    ) = JSONObject()
        .put("minutes", budget).put("light", options.light)
        .put("schedule", schedule).put("recentStudy", history)
        .put("actions", JSONArray(candidates.take(12).map {
            JSONObject().put("id", it.id).put("type", it.kind.name).put("title", it.title.take(95))
                .put("subjectId", it.subjectId).put("subject", it.subjectName)
                .put("dueEpochDay", it.dueEpochDay).put("importance", it.importance)
                .put("fact", it.detail.take(180)).put("minimumMinutes", it.minMinutes)
        })).toString()

    fun fingerprint(data: String, scope: String): String = MessageDigest.getInstance("SHA-256")
        .digest("${AiMode.SMART_TODAY_PLANNER.key}:${AiPromptRegistry[AiMode.SMART_TODAY_PLANNER].version}|$scope|$data".toByteArray())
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

    fun startable(plan: SmartPlan, catalog: List<SmartCandidate>, subjects: List<SubjectEntity>): Boolean {
        if (plan.steps.size !in 1..MAX_STEPS || plan.steps.none { it.kind != SmartKind.BREAK } ||
            plan.steps.any { it.minutes !in 1..MAX_STEP_MINUTES || it.plannedMinutes !in 1..MAX_STEP_MINUTES } ||
            plan.steps.sumOf { it.minutes } !in 1..MAX_PLAN_MINUTES ||
            plan.steps.sumOf { it.plannedMinutes } > MAX_PLAN_MINUTES ||
            plan.steps.distinctBy { it.targetId }.size != plan.steps.size) return false
        val candidateIds = catalog.map(SmartCandidate::id).toSet()
        val subjectIds = subjects.map(SubjectEntity::id).toSet()
        return plan.steps.all { step ->
            step.targetId.length in 1..120 && when (step.kind) {
                SmartKind.BREAK -> step.targetId.startsWith("break:") && step.subjectId == null
                SmartKind.MANUAL -> step.targetId.startsWith("manual:") && !step.title.isNullOrBlank() &&
                    (step.subjectId == null || step.subjectId in subjectIds)
                else -> step.targetId in candidateIds
            }
        }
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

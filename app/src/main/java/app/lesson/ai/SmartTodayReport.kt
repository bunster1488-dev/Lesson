package app.lesson.ai

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal fun SmartStep.assignmentId(): Long? = targetId.substringBefore(':')
    .takeIf { it == "homework" || it == "exam" }?.let { targetId.substringAfter(':').toLongOrNull() }

internal fun SmartStep.subjectKey(): String? = subjectId?.let { "subject:$it" }
    ?: subjectName?.trim()?.takeIf(String::isNotEmpty)?.lowercase(Locale.ROOT)

internal fun SmartStep.isHomework() = kind == SmartKind.HOMEWORK || targetId.startsWith("homework:")

internal fun SmartRun.withEvent(event: SmartStudyEvent): SmartRun {
    if (event.stepIndex !in plan.steps.indices || events.any { it.id == event.id }) return this
    return copy(
        events = (events + event.copy(id = event.id.take(160), title = event.title.take(240)))
            .takeLast(SmartTodayRules.MAX_EVENTS),
        report = null,
    )
}

internal data class SmartSubjectTime(
    val name: String,
    val originalMinutes: Int,
    val plannedMinutes: Int,
    val activeMillis: Long?,
)
internal data class SmartTaskFact(val title: String, val status: String)

internal data class SmartSessionFacts(
    val subjectCount: Int,
    val originalMinutes: Int,
    val plannedMinutes: Int,
    val activeMillis: Long?,
    val breakMillis: Long?,
    val completedHomework: Int,
    val partialHomework: Int,
    val skippedHomework: Int,
    val writtenHomework: Int,
    val markedHomework: Int,
    val cardsSaved: Int,
    val quizzes: Int,
    val topics: List<String>,
    val subjects: List<SmartSubjectTime>,
    val homework: List<SmartTaskFact>,
    val partialTiming: Boolean,
) {
    fun json(compact: Boolean = false): JSONObject = JSONObject()
        .put("subjectCount", subjectCount).put("originalMinutes", originalMinutes)
        .put("plannedMinutes", plannedMinutes).put("activeSeconds", activeMillis?.div(1000))
        .put("timingCoverage", if (activeMillis == null) "unavailable" else if (partialTiming) "partial" else "recorded")
        .put("breakSeconds", breakMillis?.div(1000)).put("homeworkCompleted", completedHomework)
        .put("homeworkPartial", partialHomework).put("homeworkSkipped", skippedHomework)
        .put("newPlannerHomework", writtenHomework).put("markedDoneInPlanner", markedHomework)
        .put("cardsSaved", cardsSaved).put("quizzesCompleted", quizzes)
        .put("topics", JSONArray(topics.take(if (compact) 3 else 16).map { it.take(if (compact) 55 else 180) }))
        .put("assignments", JSONArray(homework.take(if (compact) 3 else 16).map {
            JSONObject().put("title", it.title.take(if (compact) 75 else 200)).put("status", it.status)
        }))
        .put("subjects", JSONArray(subjects.take(if (compact) 3 else 20).map {
            JSONObject().put("subject", it.name).put("plannedMinutes", it.plannedMinutes)
                .put("activeSeconds", it.activeMillis?.div(1000))
        }))
}

internal fun SmartRun.facts(): SmartSessionFacts {
    val homework = plan.steps.withIndex().filter { it.value.isHomework() }
    val marked = events.filter { it.kind == SmartEventKind.HOMEWORK_COMPLETED }
        .mapNotNull(SmartStudyEvent::objectId).toSet()
    val completed = homework.filter { (index, step) ->
        step.assignmentId() in marked || step.kind == SmartKind.MANUAL && outcomes.getOrNull(index) == SmartOutcome.DONE
    }
    val partial = events.filter { it.kind == SmartEventKind.HOMEWORK_PARTIAL }
        .mapNotNull(SmartStudyEvent::objectId).toSet() - marked
    val completeIds = completed.mapNotNull { it.value.assignmentId() }.toSet()
    val skipped = homework.count { (index, step) ->
        step.assignmentId() !in completeIds && step.assignmentId() !in partial &&
            (outcomes.getOrNull(index) == SmartOutcome.SKIPPED || finished && index >= position)
    }
    val steps = plan.steps.withIndex().filter { it.value.kind != SmartKind.BREAK }
    val taskFacts = homework.map { (index, step) ->
        val status = when {
            step.assignmentId() in marked -> "completed"
            step.assignmentId() in partial || outcomes.getOrNull(index) == SmartOutcome.PARTIAL -> "partial"
            outcomes.getOrNull(index) == SmartOutcome.SKIPPED || finished && index >= position -> "skipped"
            else -> "remaining"
        }
        SmartTaskFact(step.title.orEmpty(), status)
    } + events.filter { it.kind == SmartEventKind.HOMEWORK_ADDED }.distinctBy(SmartStudyEvent::objectId).map {
        SmartTaskFact(it.title, if (it.objectId in marked) "completed" else if (it.objectId in partial) "partial" else "added")
    }
    val subjects = steps.groupBy { it.value.subjectKey() ?: "unspecified" }.values.map { group ->
        SmartSubjectTime(
            group.firstNotNullOfOrNull { it.value.subjectName } ?: group.first().value.title.orEmpty(),
            group.sumOf { it.value.minutes }, group.sumOf { it.value.plannedMinutes },
            timing?.let { t -> group.sumOf { t.activeMillis(it.index) } },
        )
    }
    val topics = steps.mapNotNull { (index, step) ->
        step.title?.takeIf { outcomes.getOrNull(index) in setOf(SmartOutcome.DONE, SmartOutcome.CORRECT) }
    }.plus(events.filter { it.kind == SmartEventKind.QUIZ_COMPLETED }.map(SmartStudyEvent::title))
        .filter(String::isNotBlank).distinct().take(24)
    return SmartSessionFacts(
        steps.mapNotNull { it.value.subjectKey() }.distinct().size,
        plan.steps.sumOf { it.minutes }, plan.steps.sumOf { it.plannedMinutes },
        timing?.let { t -> plan.steps.indices.sumOf(t::activeMillis) },
        timing?.intervals?.filter { it.kind == SmartIntervalKind.BREAK }?.sumOf(SmartTimeInterval::durationMillis),
        (completed.size + (marked - completeIds).size), (partial - completeIds).size, skipped,
        events.filter { it.kind == SmartEventKind.HOMEWORK_ADDED }.distinctBy(SmartStudyEvent::objectId).size,
        marked.size, events.filter { it.kind == SmartEventKind.CARDS_SAVED }.sumOf(SmartStudyEvent::count),
        events.count { it.kind == SmartEventKind.QUIZ_COMPLETED } + extraOutcomes.size, topics, subjects,
        taskFacts.filter { it.title.isNotBlank() }, (timing?.firstTrackedStepIndex ?: 0) > 0,
    )
}

internal fun studyMemory(runs: List<SmartRun>, compact: Boolean = false): JSONArray {
    val recent = runs.filter { it.finished && it.timing != null }.take(8)
    val data = recent.asSequence().flatMap { run ->
        run.plan.steps.withIndex().asSequence().mapNotNull { (index, step) ->
            val outcome = run.outcomes.getOrNull(index)
            val active = run.timing?.activeMillis(index) ?: 0L
            val subject = step.subjectName
            if (step.kind == SmartKind.BREAK || subject.isNullOrBlank() || active < 1000 || outcome == null) null
            else Triple(subject, step.kind?.name.orEmpty(), active / 1000) to (outcome to step.title.orEmpty())
        }
    }.toList()
    val mistakes = recent.flatMap { run -> run.events.mapNotNull { event ->
        val correct = event.correct
        val subject = run.plan.steps.getOrNull(event.stepIndex)?.subjectName
        if (event.kind == SmartEventKind.QUIZ_COMPLETED && correct != null && correct < event.count && subject != null)
            subject to event.title.take(100) else null
    } }.groupBy({ it.first }, { it.second })
    return JSONArray(data.groupBy { it.first.first to it.first.second }.entries.take(if (compact) 2 else 12).map { (group, entries) ->
        JSONObject().put("subject", group.first).put("activity", group.second)
            .put("sampleSize", entries.size).put("averageSeconds", entries.map { it.first.third }.average().toLong())
            .put("topics", JSONArray(entries.filter { it.second.first in setOf(SmartOutcome.CORRECT, SmartOutcome.DONE) }
                .map { it.second.second.take(100) }.filter(String::isNotBlank).distinct().take(if (compact) 1 else 3)))
            .put("confirmedErrors", JSONArray(entries.filter { it.second.first == SmartOutcome.INCORRECT }
                .map { it.second.second.take(100) }.plus(mistakes[group.first].orEmpty())
                .filter(String::isNotBlank).distinct().take(if (compact) 1 else 3)))
    })
}

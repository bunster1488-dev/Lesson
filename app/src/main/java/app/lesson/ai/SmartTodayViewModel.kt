package app.lesson.ai

import android.app.Application
import android.os.SystemClock
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsRating
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.LocalDate

internal class SmartTodayViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SmartTodayStore(application)
    private val data = SmartTodayData(application, LessonDatabase.get(application))
    private val persistence = Mutex()
    private val current = MutableStateFlow(SmartTodayState())
    val state = current.asStateFlow()
    private val notice = MutableStateFlow<String?>(null)
    val message = notice.asStateFlow()
    private var cached: SmartPlan? = null
    private var date = LocalDate.now()
    private var freeMinutes: Int? = null
    private var schedule = JSONObject()
    private var language = application.resources.configuration.locales[0].language
    private var factsJob: Job? = null
    private var snoozeJob: Job? = null
    private val bootCount by lazy {
        runCatching { Settings.Global.getInt(application.contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1).takeIf { it >= 0 }
    }

    init {
        viewModelScope.launch {
            val restored = try { store.load() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { report("STORAGE"); SmartTodayState() }
            val restoredRun = restored.run
            val run = restoredRun?.copy(timing = restoredRun.timing?.restore(clockReading()))
            cached = restored.plan
            current.value = restored.copy(run = run, plan = null, freeMinutes = freeMinutes, subjects = current.value.subjects)
            if (run != restoredRun) save()
            observeFacts()
            watchSnooze()
        }
        viewModelScope.launch {
            data.subjects.collectLatest { subjects -> current.update { it.copy(subjects = subjects) } }
        }
    }

    fun setEnvironment(day: LocalDate, available: Int?, locale: String, timetable: List<Pair<Int, Int>> = emptyList()) {
        val changedDay = day != date || language != locale
        date = day
        language = locale
        freeMinutes = available?.coerceIn(0, 1440)
        schedule = JSONObject().put("date", day.toString())
            .put("busy", org.json.JSONArray(timetable.take(24).map { (start, end) ->
                JSONObject().put("startMinute", start).put("endMinute", end)
            }))
        current.update { it.copy(freeMinutes = freeMinutes) }
        if (changedDay && factsJob != null) observeFacts() else replan()
    }

    fun setOptions(options: SmartOptions) {
        if (!current.value.ready || current.value.options == options) return
        notice.value = null
        val bounded = options.copy(minutes = options.minutes.coerceIn(1, 120))
        current.update { it.copy(options = bounded, candidates = recommendations(it.catalog, bounded)) }
        replan()
        save()
    }

    private fun observeFacts() {
        factsJob?.cancel()
        current.update { it.copy(ready = false, plan = null) }
        factsJob = viewModelScope.launch {
            try {
                data.candidates(null, date, language, limit = 96).collectLatest { catalog ->
                    current.update { it.copy(catalog = catalog, candidates = recommendations(catalog, it.options), ready = true) }
                    replan()
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { report("STORAGE") }
        }
    }

    private fun recommendations(catalog: List<SmartCandidate>, options: SmartOptions) =
        catalog.asSequence().filter { options.subjectId == null || it.subjectId == options.subjectId }
            .take(SmartTodayData.MAX_CANDIDATES).toList()

    private fun plannerInput(s: SmartTodayState, candidates: List<SmartCandidate>, compact: Boolean = false): String {
        val agenda = if (compact) JSONObject().put("date", schedule.optString("date"))
            .put("busyCount", schedule.optJSONArray("busy")?.length()) else schedule
        return SmartTodayRules.input(s.options, s.budget, candidates, agenda,
            studyMemory(s.history, compact).takeIf { s.useStudyMemory })
    }

    private fun key(s: SmartTodayState): String {
        val revisions = s.candidates.joinToString("|") { "${it.id}:${it.revision ?: it.card?.reviewCount ?: it.block?.hashCode() ?: 0}" }
        return SmartTodayRules.fingerprint(plannerInput(s, s.candidates),
            "$date|$language|${s.options.subjectId}|$revisions")
    }

    private fun replan() {
        val snapshot = current.value
        if (!snapshot.ready) return
        val key = key(snapshot)
        val saved = cached?.takeIf { it.fingerprint == key && SmartTodayRules.valid(it, snapshot.candidates, snapshot.budget) }
        current.update {
            it.copy(plan = saved ?: SmartTodayRules.local(snapshot.candidates, snapshot.budget, key, snapshot.options.light))
        }
    }

    fun refresh(ai: AiViewModel, remote: Boolean, force: Boolean = false) {
        val s = current.value
        if (ai.state.value.busy) return
        if (!s.ready) {
            if (factsJob?.isActive != true) observeFacts()
            return
        }
        notice.value = null
        if (s.budget <= 0) return report("NO_TIME")
        if (s.candidates.none { it.minMinutes <= s.budget }) return report("NO_ACTIONS")
        val key = key(s)
        if (!force && cached?.fingerprint == key) return
        if (!remote && ai.state.value.modelBytes <= 0L || remote && !ai.state.value.remoteEnabled) return report("NO_MODEL")
        val sent = if (remote) s.candidates else s.candidates.take(4).map {
            it.copy(title = it.title.take(50), detail = it.detail.take(60))
        }
        val input = plannerInput(s, sent, compact = !remote)
        val request = if (force) JSONObject(input).put("refresh", java.util.UUID.randomUUID().toString()).toString() else input
        ai.generate(
            request, gpu = false, mode = AiMode.SMART_TODAY_PLANNER,
            allowRemote = remote, requireRemote = remote, context = AiStudyContext(language = language, minutes = s.budget),
            saveStructured = { result ->
                val plan = runCatching { SmartTodayRules.aiPlan(result, sent, s.budget, key) }.getOrNull()
                withContext(Dispatchers.Main.immediate) {
                    if (plan == null) report("INVALID_PLAN")
                    else if (key(current.value) != key) report("PLAN_CHANGED")
                    else {
                        cached = plan
                        replan()
                        save()
                    }
                }
            },
        )
    }

    fun start(editedPlan: SmartPlan? = null) {
        val s = current.value
        if (!s.ready || s.run?.finished == false) return
        val plan = editedPlan ?: s.plan ?: return report(if (s.budget <= 0) "NO_TIME" else "NO_ACTIONS")
        if (editedPlan == null && !SmartTodayRules.valid(plan, s.candidates, s.budget)) return report("PLAN_CHANGED")
        if (!SmartTodayRules.startable(plan, s.catalog, s.subjects)) return report("PLAN_CHANGED")
        notice.value = null
        val at = clockReading()
        val start = at.wallTimeMillis
        val candidates = s.catalog.associateBy { it.id }
        val steps = plan.steps.map { step ->
            val candidate = candidates[step.targetId]
            if (candidate == null) step else step.copy(
                subjectId = candidate.subjectId, title = candidate.title, kind = candidate.kind,
                detail = candidate.instructions.ifBlank { candidate.detail }.take(2_000),
                subjectName = candidate.subjectName ?: step.subjectName,
            )
        }
        val minutes = steps.sumOf { it.minutes }
        val snapshot = plan.copy(steps = steps, budget = maxOf(plan.budget.coerceIn(1, SmartTodayRules.MAX_PLAN_MINUTES), minutes))
        val kind = if (steps.first().kind == SmartKind.BREAK) SmartIntervalKind.BREAK else SmartIntervalKind.ACTIVE
        val timing = SmartRunTiming(open = SmartOpenInterval(0, kind, at))
        updateRun(SmartRun(snapshot, start + minutes * 60_000L, startedAt = start, timing = timing))
    }

    fun submit(answer: List<String>? = null, rating: LessCardsRating? = null, markHomework: Boolean = false) {
        val s = current.value
        val run = active() ?: return
        if (s.working) return
        val step = run.step ?: return
        val candidate = s.catalog.firstOrNull { it.id == step.targetId }
        current.update { it.copy(working = true) }
        viewModelScope.launch {
            try {
                val result = when {
                    step.kind == SmartKind.MANUAL -> SmartOutcome.DONE
                    candidate != null -> data.complete(candidate, answer, rating, markHomework)
                    step.isHomework() && run.events.any {
                        it.kind == SmartEventKind.HOMEWORK_COMPLETED && it.objectId == step.assignmentId()
                    } -> SmartOutcome.DONE
                    else -> SmartOutcome.UNAVAILABLE
                }
                val latest = current.value.run
                if (latest != null && latest.startedAt == run.startedAt && latest.position == run.position) {
                    val homeworkId = step.assignmentId()
                    val recorded = when {
                        markHomework && homeworkId != null && step.isHomework() &&
                            candidate != null && result == SmartOutcome.DONE -> latest.withEvent(
                            SmartStudyEvent("complete:$homeworkId", SmartEventKind.HOMEWORK_COMPLETED,
                                step.title.orEmpty(), run.position, homeworkId))
                        candidate?.block?.let(StudyPackRules::isQuestion) == true &&
                            result in setOf(SmartOutcome.CORRECT, SmartOutcome.INCORRECT, SmartOutcome.PARTIAL, SmartOutcome.PENDING) ->
                            latest.withEvent(SmartStudyEvent("quiz:${step.targetId}", SmartEventKind.QUIZ_COMPLETED,
                                step.title.orEmpty(), run.position,
                                correct = if (result == SmartOutcome.CORRECT) 1 else if (result == SmartOutcome.INCORRECT) 0 else null))
                        else -> latest
                    }
                    val outcome = if (result == SmartOutcome.PENDING && step.isHomework() && recorded.events.any {
                            it.kind == SmartEventKind.HOMEWORK_PARTIAL && it.objectId == homeworkId
                        }) SmartOutcome.PARTIAL else result
                    advance(recorded, outcome)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IllegalArgumentException) { report("INVALID_ANSWER") }
            catch (_: Exception) { report("STORAGE") }
            finally { current.update { it.copy(working = false) } }
        }
    }

    fun addStudySubject(subjectId: Long?, name: String) {
        val state = current.value
        val run = state.run?.takeUnless(SmartRun::finished) ?: return
        if (state.working) return
        val title = if (subjectId == null) name.trim().take(200)
        else state.subjects.firstOrNull { it.id == subjectId }?.name ?: return report("PLAN_CHANGED")
        if (title.isBlank()) return
        val minutes = 15
        val steps = run.plan.steps
        val total = steps.sumOf(SmartStep::plannedMinutes) + minutes
        if (steps.size >= SmartTodayRules.MAX_STEPS || total > SmartTodayRules.MAX_PLAN_MINUTES) return report("PLAN_CHANGED")
        val step = SmartStep("manual:study:${java.util.UUID.randomUUID()}", minutes, "",
            subjectId = subjectId, title = title, kind = SmartKind.MANUAL, subjectName = title)
        updateRun(run.copy(plan = run.plan.copy(steps = steps + step, budget = maxOf(run.plan.budget, total)),
            expiresAt = run.expiresAt + minutes * 60_000L))
    }

    fun skip() {
        if (!current.value.working) current.value.run?.takeUnless { it.finished || it.awaitingNext }
            ?.let { advance(it, SmartOutcome.SKIPPED) }
    }

    fun finish(startedAt: Long? = null): SmartRun? {
        val state = current.value
        if (state.working) return null
        val run = state.run?.takeIf { !it.finished && (startedAt == null || it.startedAt == startedAt) } ?: return null
        val finished = run.copy(finished = true, awaitingNext = false,
            timing = run.timing?.transition(run.position, null, clockReading()))
        updateRun(finished)
        return finished
    }

    fun pause() {
        if (current.value.working) return
        val run = active() ?: return
        val timing = run.timing ?: return
        updateRun(run.copy(timing = timing.transition(run.position, SmartIntervalKind.BREAK, clockReading())))
    }

    fun resume() {
        if (current.value.working) return
        val run = current.value.run?.takeIf {
            it.timingStatus in setOf(SmartTimingStatus.PAUSED, SmartTimingStatus.INTERRUPTED) && it.position in it.plan.steps.indices
        } ?: return
        val timing = run.timing ?: SmartRunTiming(firstTrackedStepIndex = run.position)
        val kind = if (run.plannedBreak) SmartIntervalKind.BREAK else SmartIntervalKind.ACTIVE
        updateRun(run.copy(awaitingNext = false, timing = timing.transition(run.position, kind, clockReading())))
    }

    fun endBreak() {
        if (!current.value.working) current.value.run?.takeIf { it.plannedBreak && !it.finished && !it.awaitingNext }
            ?.let { advance(it, SmartOutcome.DONE) }
    }

    fun adjustPlannedMinutes(startedAt: Long, stepIndex: Int, minutes: Int) {
        if (current.value.working || minutes !in 1..SmartTodayRules.MAX_STEP_MINUTES) return
        val run = current.value.run?.takeIf { it.startedAt == startedAt && !it.finished && it.position == stepIndex } ?: return
        val step = run.plan.steps.getOrNull(stepIndex) ?: return
        val steps = run.plan.steps.toMutableList()
        steps[stepIndex] = step.copy(adjustedMinutes = minutes.takeUnless { it == step.minutes })
        if (steps.sumOf { it.plannedMinutes } > SmartTodayRules.MAX_PLAN_MINUTES) return report("PLAN_CHANGED")
        updateRun(run.copy(plan = run.plan.copy(steps = steps), timing = run.timing?.checkpoint(clockReading())))
    }

    fun correctActiveTime(startedAt: Long, stepIndex: Int, minutes: Int) {
        if (minutes !in 0..9_999) return
        val run = current.value.history.firstOrNull { it.startedAt == startedAt } ?: return
        val timing = run.timing ?: return
        if (stepIndex !in timing.firstTrackedStepIndex..run.position || stepIndex !in run.plan.steps.indices) return
        val corrected = run.copy(report = null,
            timing = timing.copy(correctionsMillis = timing.correctionsMillis + (stepIndex to minutes * 60_000L)))
        current.update { state ->
            val latest = state.run
            state.copy(
                run = if (latest != null && latest.startedAt == startedAt && latest.finished) corrected else latest,
                history = state.history.map { if (it.startedAt == startedAt) corrected else it },
            )
        }
        save()
    }

    fun checkpointTiming() {
        val run = current.value.run?.takeUnless { it.finished } ?: return
        val timing = run.timing?.takeIf { it.open != null } ?: return
        val checked = timing.checkpoint(clockReading())
        if (timing != checked) updateRun(run.copy(timing = checked))
    }

    private fun advance(run: SmartRun, outcome: SmartOutcome) {
        val next = SmartTodayRules.advance(run, outcome) ?: return
        val boundary = !next.finished && !next.plannedBreak && !run.plannedBreak &&
            run.step?.subjectKey() != next.step?.subjectKey()
        val kind = when {
            next.finished || boundary -> null
            next.plannedBreak -> SmartIntervalKind.BREAK
            else -> SmartIntervalKind.ACTIVE
        }
        updateRun(next.copy(awaitingNext = boundary,
            timing = run.timing?.transition(next.position, kind, clockReading())))
    }
    fun hide() { current.update { it.copy(hidden = true) }; save() }
    fun show() { current.update { it.copy(hidden = false, snoozedUntil = 0) }; watchSnooze(); save() }
    fun postpone() { current.update { it.copy(snoozedUntil = now() + 60 * 60_000L) }; watchSnooze(); save() }

    private fun watchSnooze() {
        snoozeJob?.cancel()
        val until = current.value.snoozedUntil.takeIf { it > 0 } ?: return
        snoozeJob = viewModelScope.launch {
            delay((until - now()).coerceAtLeast(0))
            current.update { state -> if (state.snoozedUntil == until) state.copy(snoozedUntil = 0) else state }
            save()
        }
    }

    fun exercise(ai: AiViewModel, remote: Boolean) {
        val s = current.value
        val run = active() ?: return
        if (ai.state.value.busy || s.working || run.exercise != null) return
        if ((!remote && ai.state.value.modelBytes <= 0L) || (remote && !ai.state.value.remoteEnabled)) return report("NO_MODEL")
        val step = run.step ?: return
        val candidate = s.catalog.firstOrNull { it.id == step.targetId }
        if (candidate == null && step.kind != SmartKind.MANUAL) return report("NO_EXERCISE")
        notice.value = null
        val input = JSONObject().put("instruction", "Generate one short multiple-choice exercise for this material. Return one QUIZ.")
            .put("topic", (candidate?.title ?: step.title.orEmpty()).take(150))
            .put("material", (candidate?.instructions?.ifBlank { candidate.detail } ?: step.detail.orEmpty()).take(350))
            .put("previousOutcome", run.outcomes.lastOrNull()?.name)
        ai.generate(
            input.toString(), gpu = false, mode = AiMode.GENERATE_QUIZ, allowRemote = remote, requireRemote = remote,
            context = AiStudyContext(language = language, minutes = 1),
            saveStructured = { result ->
                val quiz = result.blocks.singleOrNull()?.takeIf { it.kind == AiBlockKind.QUIZ }
                withContext(Dispatchers.Main.immediate) {
                    if (quiz == null) report("NO_EXERCISE")
                    else current.update { state ->
                        val currentRun = state.run
                        if (currentRun != null && !currentRun.finished && currentRun.startedAt == run.startedAt &&
                            currentRun.position == run.position)
                            state.copy(run = currentRun.copy(exercise = quiz)) else state
                    }
                    if (quiz != null) save()
                }
            },
        )
    }

    fun submitExercise(answer: List<String>) {
        val run = active() ?: return
        val exercise = run.exercise ?: return
        if (run.exerciseOutcome != null) return
        val verdict = runCatching { StudyPackRules.grade(exercise, answer) }.getOrNull() ?: return report("INVALID_ANSWER")
        val outcome = if (verdict == StudyPackVerdict.CORRECT) SmartOutcome.CORRECT else SmartOutcome.INCORRECT
        updateRun(run.copy(exerciseOutcome = outcome,
            extraOutcomes = (run.extraOutcomes + outcome).takeLast(SmartTodayRules.MAX_STEPS)))
    }

    suspend fun recordStudyEvent(sessionId: Long, event: SmartStudyEvent): Boolean {
        if (!updateEventRun(sessionId) { it.withEvent(event) }) return false
        return persist()
    }

    suspend fun removeStudyEvent(sessionId: Long, eventId: String) {
        if (updateEventRun(sessionId) { it.copy(events = it.events.filterNot { event -> event.id == eventId }, report = null) }) {
            persist()
        }
    }

    private fun updateEventRun(id: Long, edit: (SmartRun) -> SmartRun): Boolean {
        val state = current.value
        val match = state.run?.takeIf { it.startedAt == id } ?: state.history.firstOrNull { it.startedAt == id } ?: return false
        val updated = edit(match)
        current.update { s -> s.copy(
            run = if (s.run?.startedAt == id) updated else s.run,
            history = s.history.map { if (it.startedAt == id) updated else it },
        ) }
        return true
    }

    fun setStudyMemory(enabled: Boolean) {
        if (enabled == current.value.useStudyMemory) return
        current.update { it.copy(useStudyMemory = enabled) }
        replan()
        save()
    }

    fun editStudyNote(sessionId: Long, value: String) {
        updateHistory(sessionId) { it.copy(learningNote = value.trim().take(500)) }
    }

    fun deleteStudyHistory(sessionId: Long? = null) {
        current.update { state ->
            state.copy(
                run = state.run?.takeUnless { it.finished && (sessionId == null || it.startedAt == sessionId) },
                history = if (sessionId == null) emptyList() else state.history.filterNot { it.startedAt == sessionId },
            )
        }
        replan()
        save()
    }

    fun generateReport(ai: AiViewModel, remote: Boolean, startedAt: Long) {
        val s = current.value
        if (ai.state.value.busy) return
        val run = s.run?.takeIf { it.finished && it.startedAt == startedAt }
            ?: s.history.firstOrNull { it.startedAt == startedAt && it.finished } ?: return
        if (!remote && ai.state.value.modelBytes <= 0L || remote && !ai.state.value.remoteEnabled) return report("NO_MODEL")
        notice.value = null
        val confirmed = run.facts().json()
        val facts = confirmed.toString()
        ai.generate(
            SmartTodayReportInput(run.facts().json(compact = !remote)).toPrompt(), gpu = false, mode = AiMode.SMART_TODAY_REPORT,
            allowRemote = remote, requireRemote = remote, context = AiStudyContext(language = language),
            saveStructured = { result ->
                val response = runCatching { AiPromptRegistry.smartTodayReport(result) }.getOrNull()
                withContext(Dispatchers.Main.immediate) {
                    if (response == null || result.proposals.isNotEmpty()) {
                        report("INVALID_REPORT")
                    } else updateHistory(startedAt) {
                        if (it.facts().json().toString() != facts) it
                        else it.copy(report = SmartReport(response.summary.take(1_300), response.recommendations.take(5)))
                    }
                }
            },
        )
    }

    private fun updateHistory(startedAt: Long, edit: (SmartRun) -> SmartRun) {
        current.update { s ->
            val entry = s.history.firstOrNull { it.startedAt == startedAt } ?: return@update s
            val updated = edit(entry)
            s.copy(
                run = if (s.run?.startedAt == startedAt) updated else s.run,
                history = s.history.map { if (it.startedAt == startedAt) updated else it },
            )
        }
        save()
    }

    private fun active(): SmartRun? = current.value.run?.takeIf { it.timingStatus == SmartTimingStatus.ACTIVE && !it.awaitingNext }

    private fun updateRun(run: SmartRun) {
        current.update { s -> s.copy(run = run, history = if (run.finished)
            (listOf(run) + s.history.filterNot { it.startedAt == run.startedAt }).take(SMART_TODAY_HISTORY_LIMIT) else s.history) }
        save()
    }

    private fun save() {
        viewModelScope.launch { persist() }
    }

    private suspend fun persist(): Boolean = persistence.withLock {
        try {
            store.save(current.value, cached)
            true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            report("STORAGE")
            false
        }
    }

    private fun now() = System.currentTimeMillis()
    private fun clockReading() = SmartClockReading(now(), SystemClock.elapsedRealtime(), bootCount)
    private fun report(code: String) { notice.value = code }
}

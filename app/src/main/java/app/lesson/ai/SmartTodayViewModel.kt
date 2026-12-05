package app.lesson.ai

import android.app.Application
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
import org.json.JSONObject
import java.time.LocalDate

internal class SmartTodayViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SmartTodayStore(application)
    private val data = SmartTodayData(application, LessonDatabase.get(application))
    private val current = MutableStateFlow(SmartTodayState())
    val state = current.asStateFlow()
    private val notice = MutableStateFlow<String?>(null)
    val message = notice.asStateFlow()
    private var cached: SmartPlan? = null
    private var date = LocalDate.now()
    private var freeMinutes: Int? = null
    private var language = application.resources.configuration.locales[0].language
    private var factsJob: Job? = null
    private var clockJob: Job? = null
    private var snoozeJob: Job? = null

    init {
        viewModelScope.launch {
            val restored = try { store.load() }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { report("STORAGE"); SmartTodayState() }
            cached = restored.plan
            current.value = restored.copy(plan = null, freeMinutes = freeMinutes, subjects = current.value.subjects)
            observeFacts()
            watchClock()
            watchSnooze()
        }
        viewModelScope.launch {
            data.subjects.collectLatest { subjects -> current.update { it.copy(subjects = subjects) } }
        }
    }

    fun setEnvironment(day: LocalDate, available: Int?, locale: String) {
        val changedDay = day != date || language != locale
        date = day
        language = locale
        freeMinutes = available?.coerceIn(0, 1440)
        current.update { it.copy(freeMinutes = freeMinutes) }
        if (changedDay && factsJob != null) observeFacts() else replan()
        val run = current.value.run?.takeUnless { it.finished }
        if (run != null && freeMinutes != null) {
            val cap = now() + freeMinutes!! * 60_000L
            if (cap < run.expiresAt) updateRun(run.copy(expiresAt = cap))
        }
    }

    fun setOptions(options: SmartOptions) {
        if (!current.value.ready || current.value.options == options) return
        notice.value = null
        val bounded = options.copy(minutes = options.minutes.coerceIn(1, 120))
        val changedSubject = bounded.subjectId != current.value.options.subjectId
        current.update { it.copy(options = bounded) }
        if (changedSubject) observeFacts() else replan()
        save()
    }

    private fun observeFacts() {
        factsJob?.cancel()
        current.update { it.copy(ready = false, plan = null) }
        factsJob = viewModelScope.launch {
            try {
                data.candidates(current.value.options.subjectId, date, language).collectLatest { candidates ->
                    current.update { it.copy(candidates = candidates, ready = true) }
                    replan()
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { report("STORAGE") }
        }
    }

    private fun key(s: SmartTodayState): String {
        val revisions = s.candidates.joinToString("|") { "${it.id}:${it.revision ?: it.card?.reviewCount ?: it.block?.hashCode() ?: 0}" }
        return SmartTodayRules.fingerprint(SmartTodayRules.input(s.options, s.budget, s.candidates),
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
        val sent = if (remote) s.candidates else s.candidates.take(5).map {
            it.copy(title = it.title.take(65), detail = it.detail.take(85))
        }
        val input = SmartTodayRules.input(s.options, s.budget, sent)
        val request = if (force) JSONObject(input).put("refresh", java.util.UUID.randomUUID().toString()).toString() else input
        ai.generate(
            request, gpu = false, mode = AiMode.SMART_TODAY,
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

    fun start() {
        val s = current.value
        if (!s.ready || s.run?.finished == false) return
        val plan = s.plan ?: return report(if (s.budget <= 0) "NO_TIME" else "NO_ACTIONS")
        if (!SmartTodayRules.valid(plan, s.candidates, s.budget)) return report("PLAN_CHANGED")
        notice.value = null
        val start = now()
        updateRun(SmartRun(plan, start + plan.steps.sumOf { it.minutes } * 60_000L, startedAt = start))
    }

    fun submit(answer: List<String>? = null, rating: LessCardsRating? = null, markHomework: Boolean = false) {
        val s = current.value
        val run = active() ?: return
        if (s.working) return
        val target = run.plan.steps.getOrNull(run.position)?.targetId ?: return
        val candidate = s.candidates.firstOrNull { it.id == target }
        current.update { it.copy(working = true) }
        viewModelScope.launch {
            try {
                val result = if (candidate == null) SmartOutcome.UNAVAILABLE else data.complete(candidate, answer, rating, markHomework)
                val latest = current.value.run
                if (latest != null && latest.startedAt == run.startedAt && latest.position == run.position)
                    SmartTodayRules.advance(latest, result)?.let(::updateRun)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IllegalArgumentException) { report("INVALID_ANSWER") }
            catch (_: Exception) { report("STORAGE") }
            finally { current.update { it.copy(working = false) } }
        }
    }

    fun skip() { if (!current.value.working) active()?.let { SmartTodayRules.advance(it, SmartOutcome.SKIPPED)?.let(::updateRun) } }
    fun finish() { if (!current.value.working) current.value.run?.takeUnless { it.finished }?.let { updateRun(it.copy(finished = true)) } }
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
        if (ai.state.value.busy || s.working || run.exercise != null || run.expiresAt - now() < 60_000L) return
        if ((!remote && ai.state.value.modelBytes <= 0L) || (remote && !ai.state.value.remoteEnabled)) return report("NO_MODEL")
        val target = run.plan.steps.getOrNull(run.position)?.targetId ?: return
        val candidate = s.candidates.firstOrNull { it.id == target } ?: return report("NO_EXERCISE")
        notice.value = null
        val input = JSONObject().put("instruction", "Generate one short multiple-choice exercise for this material. Return one QUIZ.")
            .put("topic", candidate.title.take(150)).put("material", candidate.detail.take(350))
            .put("previousOutcome", run.outcomes.lastOrNull()?.name)
        ai.generate(
            input.toString(), gpu = false, mode = AiMode.GENERATE_QUIZ, allowRemote = remote, requireRemote = remote,
            context = AiStudyContext(language = language, minutes = 1),
            saveStructured = { result ->
                val quiz = result.blocks.singleOrNull()?.takeIf { it.kind == AiBlockKind.QUIZ }
                if (quiz == null) report("NO_EXERCISE")
                else current.update { state ->
                    val currentRun = state.run
                    if (currentRun != null && !currentRun.finished && currentRun.startedAt == run.startedAt &&
                        currentRun.position == run.position && currentRun.expiresAt > now())
                        state.copy(run = currentRun.copy(exercise = quiz)) else state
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
        updateRun(run.copy(exerciseOutcome = outcome, extraOutcomes = (run.extraOutcomes + outcome).takeLast(12)))
    }

    private fun active(): SmartRun? {
        val run = current.value.run?.takeUnless { it.finished } ?: return null
        if (run.expiresAt <= now()) { report("TIME_UP"); finish(); return null }
        return run
    }

    private fun updateRun(run: SmartRun) {
        current.update { s -> s.copy(run = run, history = if (run.finished)
            (listOf(run) + s.history.filterNot { it.startedAt == run.startedAt }).take(30) else s.history) }
        save()
        watchClock()
    }

    private fun watchClock() {
        clockJob?.cancel()
        val expires = current.value.run?.takeUnless { it.finished }?.expiresAt ?: return
        clockJob = viewModelScope.launch {
            delay((expires - now()).coerceAtLeast(0))
            if (current.value.working) delay(1_000)
            if (!current.value.working) { report("TIME_UP"); finish() } else watchClock()
        }
    }

    private fun save() {
        val s = current.value
        val plan = cached
        viewModelScope.launch {
            try { store.save(s, plan) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { report("STORAGE") }
        }
    }

    private fun now() = System.currentTimeMillis()
    private fun report(code: String) { notice.value = code }
}

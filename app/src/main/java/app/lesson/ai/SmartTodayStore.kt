package app.lesson.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Context.smartTodayData by preferencesDataStore("lesson-smart-today")
internal const val SMART_TODAY_HISTORY_LIMIT = 30

internal class SmartTodayStore(context: Context) {
    private val data = context.applicationContext.smartTodayData
    private val key = stringPreferencesKey("snapshot-v1")
    suspend fun load(): SmartTodayState {
        val raw = data.data.first()[key]
        if (raw.isNullOrEmpty()) return SmartTodayState()
        return withContext(Dispatchers.Default) { SmartTodayCodec.decode(raw) }
    }

    suspend fun save(state: SmartTodayState, cached: SmartPlan?) {
        data.edit { it[key] = SmartTodayCodec.encode(state, cached) }
    }
}

internal object SmartTodayCodec {
    fun encode(state: SmartTodayState, cached: SmartPlan?): String = JSONObject()
        .put("minutes", state.options.minutes).put("subject", state.options.subjectId).put("light", state.options.light)
        .put("hidden", state.hidden).put("until", state.snoozedUntil).put("cached", cached?.let(::plan))
        .put("useStudyMemory", state.useStudyMemory)
        .put("run", state.run?.let(::run))
        .put("history", JSONArray(state.history.take(SMART_TODAY_HISTORY_LIMIT).map(::run))).toString()

    fun decode(raw: String?): SmartTodayState {
        val json = runCatching { JSONObject(raw.orEmpty()) }.getOrNull() ?: return SmartTodayState()
        val history = json.optJSONArray("history") ?: JSONArray()
        return SmartTodayState(
            options = SmartOptions(json.optInt("minutes", 15).coerceIn(1, 120), json.optLong("subject").takeIf { it > 0 }, json.optBoolean("light")),
            plan = json.optJSONObject("cached")?.let { runCatching { decodePlan(it) }.getOrNull() },
            run = json.optJSONObject("run")?.let { runCatching { decodeRun(it) }.getOrNull() },
            history = (0 until minOf(SMART_TODAY_HISTORY_LIMIT, history.length())).mapNotNull {
                runCatching { decodeRun(history.getJSONObject(it)) }.getOrNull()
            },
            hidden = json.optBoolean("hidden"), snoozedUntil = json.optLong("until"),
            useStudyMemory = json.optBoolean("useStudyMemory", true),
        )
    }

    private fun plan(p: SmartPlan) = JSONObject().put("reason", p.reason).put("ai", p.isAi)
        .put("budget", p.budget).put("key", p.fingerprint).put("steps", JSONArray(p.steps.map {
            JSONObject().put("id", it.targetId).put("minutes", it.minutes).put("goal", it.goal)
                .put("subjectId", it.subjectId).put("title", it.title).put("adjustedMinutes", it.adjustedMinutes)
                .put("kind", it.kind?.name).put("detail", it.detail).put("subjectName", it.subjectName)
        }))

    private fun decodePlan(p: JSONObject): SmartPlan {
        val steps = p.getJSONArray("steps")
        require(steps.length() in 1..SmartTodayRules.MAX_STEPS)
        val list = List(steps.length()) {
            val s = steps.getJSONObject(it)
            SmartStep(
                s.getString("id").take(120), s.getInt("minutes"), s.getString("goal").take(240),
                s.optLong("subjectId").takeIf { id -> id > 0 },
                s.optString("title").take(240).takeIf(String::isNotBlank),
                s.optInt("adjustedMinutes").takeIf { minutes -> minutes in 1..SmartTodayRules.MAX_STEP_MINUTES },
                SmartKind.entries.firstOrNull { kind -> kind.name == s.optString("kind") },
                s.optString("detail").take(2_000).takeIf(String::isNotBlank),
                s.optString("subjectName").take(180).takeIf(String::isNotBlank),
            )
        }
        val budget = p.getInt("budget")
        require(budget in 1..SmartTodayRules.MAX_PLAN_MINUTES &&
            list.all { it.minutes in 1..minOf(budget, SmartTodayRules.MAX_STEP_MINUTES) } &&
            list.distinctBy { it.targetId }.size == list.size && list.sumOf { it.minutes } <= budget &&
            list.sumOf { it.plannedMinutes } <= SmartTodayRules.MAX_PLAN_MINUTES)
        return SmartPlan(p.getString("reason").take(1200), list, p.getBoolean("ai"), budget, p.getString("key").take(64))
    }

    private fun run(r: SmartRun) = JSONObject().put("plan", plan(r.plan)).put("date", r.startedAt).put("until", r.expiresAt)
        .put("index", r.position).put("finished", r.finished).put("outcomes", JSONArray(r.outcomes.map { it.name }))
        .put("extraOutcomes", JSONArray(r.extraOutcomes.take(SmartTodayRules.MAX_STEPS).map { it.name }))
        .put("timing", r.timing?.let(::timing))
        .put("awaitingNext", r.awaitingNext)
        .put("exercise", r.exercise?.takeIf { it.kind == AiBlockKind.QUIZ }?.let(StudyPackCodec::encodeBlock))
        .put("exerciseOutcome", r.exerciseOutcome?.name)
        .put("learningNote", r.learningNote)
        .put("report", r.report?.let {
            JSONObject().put("summary", it.summary).put("recommendations", JSONArray(it.recommendations))
        })
        .put("events", JSONArray(r.events.takeLast(SmartTodayRules.MAX_EVENTS).map { event ->
            JSONObject().put("id", event.id).put("kind", event.kind.name).put("title", event.title)
                .put("step", event.stepIndex).put("objectId", event.objectId).put("count", event.count)
                .put("correct", event.correct)
        }))

    private fun decodeRun(r: JSONObject): SmartRun {
        val plan = decodePlan(r.getJSONObject("plan"))
        val index = r.getInt("index")
        val outcomes = r.getJSONArray("outcomes")
        require(index in 0..plan.steps.size && outcomes.length() == index)
        val extras = r.optJSONArray("extraOutcomes") ?: JSONArray()
        val started = r.getLong("date")
        val until = r.getLong("until")
        require(started > 0 && until in started..(started + plan.budget * 60_000L))
        val finished = r.getBoolean("finished")
        val exercise = r.optJSONObject("exercise")?.let {
            runCatching {
                AiResponseValidator.parse(JSONObject().put("blocks", JSONArray().put(it)).toString(),
                    AiPromptRegistry[AiMode.GENERATE_QUIZ], emptyList()).blocks.single().takeIf { it.kind == AiBlockKind.QUIZ }
            }.getOrNull()
        }
        return SmartRun(
            plan, until, index, List(index) { SmartOutcome.valueOf(outcomes.getString(it)) }, finished, started,
            exercise = exercise,
            exerciseOutcome = exercise?.let { SmartOutcome.entries.firstOrNull { it.name == r.optString("exerciseOutcome") } },
            extraOutcomes = List(minOf(extras.length(), SmartTodayRules.MAX_STEPS)) { SmartOutcome.valueOf(extras.getString(it)) },
            timing = r.optJSONObject("timing")?.let { timing ->
                runCatching { decodeTiming(timing, index, plan.steps.size, finished) }.getOrNull()
            },
            awaitingNext = r.optBoolean("awaitingNext") && !finished && index in plan.steps.indices,
            events = decodeEvents(r.optJSONArray("events"), plan.steps.size),
            report = r.optJSONObject("report")?.let { report ->
                val summary = report.optString("summary").take(1_300)
                val recs = report.optJSONArray("recommendations") ?: JSONArray()
                SmartReport(summary, List(minOf(recs.length(), 5)) { recs.optString(it).take(600) })
                    .takeIf { it.summary.isNotBlank() && it.recommendations.isNotEmpty() }
            },
            learningNote = r.optString("learningNote").take(500),
        )
    }

    private fun decodeEvents(array: JSONArray?, stepCount: Int): List<SmartStudyEvent> {
        if (array == null) return emptyList()
        return (0 until minOf(array.length(), SmartTodayRules.MAX_EVENTS)).mapNotNull { index ->
            runCatching {
                val item = array.getJSONObject(index)
                val id = item.getString("id").take(160)
                val step = item.getInt("step")
                val count = item.getInt("count")
                require(id.isNotBlank() && step in 0 until stepCount && count in 1..200)
                SmartStudyEvent(id, SmartEventKind.valueOf(item.getString("kind")), item.optString("title").take(240), step,
                    item.optLong("objectId").takeIf { it > 0 }, count,
                    item.optInt("correct", -1).takeIf { it in 0..count })
            }.getOrNull()
        }.distinctBy(SmartStudyEvent::id)
    }
    private fun timing(timing: SmartRunTiming) = JSONObject()
        .put("firstTrackedStepIndex", timing.firstTrackedStepIndex)
        .put("intervals", JSONArray(timing.intervals.map {
            JSONObject().put("step", it.stepIndex).put("kind", it.kind.name).put("start", it.startedAtMillis)
                .put("end", it.endedAtMillis).put("duration", it.durationMillis)
        }))
        .put("open", timing.open?.let {
            JSONObject().put("step", it.stepIndex).put("kind", it.kind.name)
                .put("start", reading(it.started)).put("checkpoint", reading(it.checkpoint))
        })
        .put("corrections", JSONObject().apply {
            timing.correctionsMillis.forEach { (stepIndex, duration) -> put(stepIndex.toString(), duration) }
        })

    private fun reading(reading: SmartClockReading) = JSONObject()
        .put("wall", reading.wallTimeMillis).put("elapsed", reading.elapsedRealtimeMillis).put("boot", reading.bootCount)

    private fun decodeTiming(json: JSONObject, position: Int, stepCount: Int, finished: Boolean): SmartRunTiming {
        val first = json.getInt("firstTrackedStepIndex")
        require(first in 0 until stepCount && first <= position)
        val intervals = json.getJSONArray("intervals")
        val open = json.optJSONObject("open")?.let {
            val index = it.getInt("step")
            val start = decodeReading(it.getJSONObject("start"))
            val checkpoint = decodeReading(it.getJSONObject("checkpoint"))
            require(!finished && index == position && index in first until stepCount &&
                checkpoint.bootCount == start.bootCount && checkpoint.elapsedRealtimeMillis >= start.elapsedRealtimeMillis)
            SmartOpenInterval(index, SmartIntervalKind.valueOf(it.getString("kind")), start, checkpoint)
        }
        val corrections = json.getJSONObject("corrections")
        return SmartRunTiming(
            intervals = List(intervals.length()) { index ->
                val entry = intervals.getJSONObject(index)
                val step = entry.getInt("step")
                val start = entry.getLong("start")
                val end = entry.getLong("end")
                val duration = entry.getLong("duration")
                require(step in first until stepCount && step <= position && start > 0 && end > 0 && duration >= 0)
                SmartTimeInterval(step, SmartIntervalKind.valueOf(entry.getString("kind")), start, end, duration)
            },
            open = open,
            correctionsMillis = corrections.keys().asSequence().associate { key ->
                val step = key.toInt()
                val duration = corrections.getLong(key)
                require(step in first until stepCount && step <= position && duration >= 0)
                step to duration
            },
            firstTrackedStepIndex = first,
        )
    }

    private fun decodeReading(json: JSONObject): SmartClockReading {
        val wall = json.getLong("wall")
        val elapsed = json.getLong("elapsed")
        require(wall > 0 && elapsed >= 0)
        return SmartClockReading(wall, elapsed, json.optInt("boot", -1).takeIf { it >= 0 })
    }
}

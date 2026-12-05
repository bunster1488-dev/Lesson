package app.lesson.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.smartTodayData by preferencesDataStore("lesson-smart-today")

internal class SmartTodayStore(context: Context) {
    private val data = context.applicationContext.smartTodayData
    private val key = stringPreferencesKey("snapshot-v1")
    suspend fun load(): SmartTodayState = SmartTodayCodec.decode(data.data.first()[key])
    suspend fun save(state: SmartTodayState, cached: SmartPlan?) {
        data.edit { it[key] = SmartTodayCodec.encode(state, cached) }
    }
}

internal object SmartTodayCodec {
    fun encode(state: SmartTodayState, cached: SmartPlan?): String = JSONObject()
        .put("minutes", state.options.minutes).put("subject", state.options.subjectId).put("light", state.options.light)
        .put("hidden", state.hidden).put("until", state.snoozedUntil).put("cached", cached?.let(::plan))
        .put("run", state.run?.let(::run)).put("history", JSONArray(state.history.take(30).map(::run))).toString()

    fun decode(raw: String?): SmartTodayState {
        val json = runCatching { JSONObject(raw.orEmpty()) }.getOrNull() ?: return SmartTodayState()
        val history = json.optJSONArray("history") ?: JSONArray()
        return SmartTodayState(
            options = SmartOptions(json.optInt("minutes", 15).coerceIn(1, 120), json.optLong("subject").takeIf { it > 0 }, json.optBoolean("light")),
            plan = json.optJSONObject("cached")?.let { runCatching { decodePlan(it) }.getOrNull() },
            run = json.optJSONObject("run")?.let { runCatching { decodeRun(it) }.getOrNull() },
            history = (0 until minOf(30, history.length())).mapNotNull { runCatching { decodeRun(history.getJSONObject(it)) }.getOrNull() },
            hidden = json.optBoolean("hidden"), snoozedUntil = json.optLong("until"),
        )
    }

    private fun plan(p: SmartPlan) = JSONObject().put("reason", p.reason).put("ai", p.isAi)
        .put("budget", p.budget).put("key", p.fingerprint).put("steps", JSONArray(p.steps.map {
            JSONObject().put("id", it.targetId).put("minutes", it.minutes).put("goal", it.goal)
        }))

    private fun decodePlan(p: JSONObject): SmartPlan {
        val steps = p.getJSONArray("steps")
        require(steps.length() in 1..6)
        val list = List(steps.length()) {
            val s = steps.getJSONObject(it)
            SmartStep(s.getString("id").take(120), s.getInt("minutes"), s.getString("goal").take(240))
        }
        val budget = p.getInt("budget")
        require(budget in 1..120 && list.all { it.minutes in 1..budget } && list.distinctBy { it.targetId }.size == list.size &&
            list.sumOf { it.minutes } <= budget)
        return SmartPlan(p.getString("reason").take(1200), list, p.getBoolean("ai"), budget, p.getString("key").take(64))
    }

    private fun run(r: SmartRun) = JSONObject().put("plan", plan(r.plan)).put("date", r.startedAt).put("until", r.expiresAt)
        .put("index", r.position).put("finished", r.finished).put("outcomes", JSONArray(r.outcomes.map { it.name }))
        .put("extraOutcomes", JSONArray(r.extraOutcomes.take(12).map { it.name }))

    private fun decodeRun(r: JSONObject): SmartRun {
        val plan = decodePlan(r.getJSONObject("plan"))
        val index = r.getInt("index")
        val outcomes = r.getJSONArray("outcomes")
        require(index in 0..plan.steps.size && outcomes.length() == index)
        val extras = r.optJSONArray("extraOutcomes") ?: JSONArray()
        val started = r.getLong("date")
        val until = r.getLong("until")
        require(started > 0 && until in started..(started + plan.budget * 60_000L))
        return SmartRun(plan, until, index, List(index) { SmartOutcome.valueOf(outcomes.getString(it)) },
            r.getBoolean("finished"), started, extraOutcomes = List(minOf(extras.length(), 12)) { SmartOutcome.valueOf(extras.getString(it)) })
    }
}

package app.lesson.visual

import android.content.Context
import app.lesson.ui.GraphViewport
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.visualDataStore by preferencesDataStore("lesson-visuals")

internal data class VisualPosition(
    val yaw: Float = .65f, val pitch: Float = .52f, val zoom: Float = 1f,
    val panX: Float = 0f, val panY: Float = 0f,
    val stage: Int = 1, val section: Boolean = false, val level: Float = .5f,
    val hidden: Boolean = false, val labels: Boolean = true, val diagonal: Boolean = false,
    val face: Int = -1, val graph: GraphViewport = GraphViewport(),
) {
    fun json() = JSONObject().put("yaw", yaw).put("pitch", pitch).put("zoom", zoom)
        .put("panX", panX).put("panY", panY).put("stage", stage).put("section", section)
        .put("level", level).put("hidden", hidden).put("labels", labels).put("diagonal", diagonal).put("face", face)
        .put("graphX", graph.x).put("graphY", graph.y).put("graphSpan", graph.span)

    companion object {
        fun read(o: JSONObject): VisualPosition {
            fun number(key: String, default: Float, low: Float, high: Float) =
                (o.opt(key) as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(low, high) ?: default
            return VisualPosition(
                number("yaw", .65f, -7f, 7f), number("pitch", .52f, -1.56f, 1.56f), number("zoom", 1f, .5f, 4f),
                number("panX", 0f, -2f, 2f), number("panY", 0f, -2f, 2f), o.optInt("stage", 1).coerceIn(0, 2),
                o.optBoolean("section"), number("level", .5f, .02f, .98f), o.optBoolean("hidden"),
                o.optBoolean("labels", true), o.optBoolean("diagonal"), o.optInt("face", -1).coerceIn(-1, 500),
                GraphViewport(number("graphX", 0f, -1_000_000f, 1_000_000f).toDouble(),
                    number("graphY", 0f, -1_000_000f, 1_000_000f).toDouble(),
                    number("graphSpan", 10f, .08f, 10_000f).toDouble()),
            )
        }
    }
}

internal data class SavedVisual(val id: String, val scene: VisualSpec, val position: VisualPosition)

internal class VisualLibrary(context: Context) {
    private val store = context.applicationContext.visualDataStore
    private val key = stringPreferencesKey("scenes")
    val visuals = store.data.map { read(it[key]) }

    suspend fun save(item: SavedVisual) {
        store.edit { prefs ->
            val recent = (listOf(item) + read(prefs[key]).filterNot { it.id == item.id }).take(30)
            prefs[key] = JSONArray(recent.map {
                JSONObject().put("id", it.id).put("scene", it.scene.json()).put("position", it.position.json())
            }).toString()
        }
    }

    private fun read(raw: String?): List<SavedVisual> {
        val entries = runCatching { JSONArray(raw ?: "[]") }.getOrElse { JSONArray() }
        return (0 until minOf(entries.length(), 30)).mapNotNull { index ->
            runCatching {
                val item = entries.getJSONObject(index)
                SavedVisual(item.getString("id"), VisualSpec.parse(item.getJSONObject("scene")),
                    VisualPosition.read(item.getJSONObject("position")))
            }.getOrNull()
        }
    }
}

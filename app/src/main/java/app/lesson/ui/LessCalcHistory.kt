package app.lesson.ui

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException

private val Context.lessCalcHistory by preferencesDataStore(name = "lesscalc_history")

internal object LessCalcHistory {
    private val key = stringPreferencesKey("inputs")
    private const val limit = 8

    fun recent(context: Context): Flow<List<String>> = context.lessCalcHistory.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { decode(it[key]) }

    suspend fun record(context: Context, input: String): Boolean = try {
        context.lessCalcHistory.edit { preferences ->
            val inputs = (listOf(input) + decode(preferences[key])).distinct().take(limit)
            preferences[key] = JSONArray(inputs).toString()
        }
        true
    } catch (_: IOException) {
        false
    }

    private fun decode(serialized: String?): List<String> {
        if (serialized == null) return emptyList()
        val values = try {
            JSONArray(serialized)
        } catch (_: JSONException) {
            return emptyList()
        }
        return List(values.length().coerceAtMost(limit)) { values.optString(it) }.filter(String::isNotBlank)
    }
}

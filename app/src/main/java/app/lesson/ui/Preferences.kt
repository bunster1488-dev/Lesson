package app.lesson.ui

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import java.io.IOException
import kotlinx.coroutines.flow.catch
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException

private val Context.lessonPreferences by preferencesDataStore(
    name = "lesson-settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)
data class Preferences(val theme:String="amoled",val language:String="system",val reducedMotion:Boolean=false,val haptics:Boolean=true,val accent:Int=0,val quickLessonGesture:Boolean=true,val homeTimetable:Boolean=true,val homeAssignments:Boolean=true,val silenceDuringLessons:Boolean=true,val homeAssignmentsFirst:Boolean=false)
class PreferencesStore(context:Context) {
    private val store = context.applicationContext.lessonPreferences
    private val theme = stringPreferencesKey("theme")
    private val language = stringPreferencesKey("language")
    private val motion = booleanPreferencesKey("reducedMotion")
    private val haptics = booleanPreferencesKey("haptics")
    private val accent = intPreferencesKey("accent")
    private val quickLessonGesture = booleanPreferencesKey("quick-lesson-gesture")
    private val homeTimetable = booleanPreferencesKey("home-timetable")
    private val homeAssignments = booleanPreferencesKey("home-assignments")
    private val silenceDuringLessons = booleanPreferencesKey("silence-during-lessons")
    private val homeAssignmentsFirst = booleanPreferencesKey("home-assignments-first")
    private val calculatorHistoryKey = stringPreferencesKey("calculator-history")
    private val data = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }
    val flow = data.map { Preferences(it[theme]?:"amoled",it[language]?:"system",it[motion]?:false,it[haptics]?:true,it[accent]?:0,it[quickLessonGesture]?:true,it[homeTimetable]?:true,it[homeAssignments]?:true,it[silenceDuringLessons]?:true,it[homeAssignmentsFirst]?:false) }
    val calculatorHistory = data.map { readCalculatorHistory(it[calculatorHistoryKey]) }

    suspend fun saveCalculation(entry: String) {
        store.edit { settings ->
            val history = readCalculatorHistory(settings[calculatorHistoryKey])
            val updated = (listOf(entry) + history.filterNot { it == entry }).take(8)
            settings[calculatorHistoryKey] = JSONArray(updated).toString()
        }
    }

    private fun readCalculatorHistory(raw: String?): List<String> {
        if (raw == null) return emptyList()
        return try {
            val entries = JSONArray(raw)
            List(minOf(entries.length(), 8)) { entries.getString(it) }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    suspend fun save(p:Preferences) { store.edit { it[theme]=p.theme;it[language]=p.language;it[motion]=p.reducedMotion;it[haptics]=p.haptics;it[accent]=p.accent;it[quickLessonGesture]=p.quickLessonGesture;it[homeTimetable]=p.homeTimetable;it[homeAssignments]=p.homeAssignments;it[silenceDuringLessons]=p.silenceDuringLessons;it[homeAssignmentsFirst]=p.homeAssignmentsFirst } }
}

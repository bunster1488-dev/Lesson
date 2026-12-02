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
object HomeWidgetIds {
    val all = listOf("clock", "lesson", "schedule", "assignments", "exams", "grades", "substitutions", "quick_ai", "lesscards", "notes")
    val defaults = listOf("lesson", "schedule", "assignments")
    fun sanitize(values: List<String>): List<String> = values.filter { it in all }.distinct().take(all.size)
}

object HomeWidgetSize {
    const val COMPACT = 0
    const val STANDARD = 1
    const val EXPANDED = 2
    fun sanitize(value: Int): Int = value.coerceIn(COMPACT, EXPANDED)
}

data class Preferences(val theme:String="amoled",val language:String="system",val reducedMotion:Boolean=false,val haptics:Boolean=true,val accent:Int=0,val quickLessonGesture:Boolean=true,val homeTimetable:Boolean=true,val homeAssignments:Boolean=true,val silenceDuringLessons:Boolean=true,val homeAssignmentsFirst:Boolean=false,val homeWidgets:List<String> = HomeWidgetIds.defaults,val schoolClass:String="",val homeWidgetSizes:Map<String,Int> = emptyMap(),val awayDays:Set<Long> = emptySet(),val studentName:String="",val profileSetupComplete:Boolean=false,val customAccentColor:Int?=null)
class PreferencesStore(context:Context) {
    private val store = context.applicationContext.lessonPreferences
    private val theme = stringPreferencesKey("theme")
    private val language = stringPreferencesKey("language")
    private val motion = booleanPreferencesKey("reducedMotion")
    private val haptics = booleanPreferencesKey("haptics")
    private val accent = intPreferencesKey("accent")
    private val customAccentColor = intPreferencesKey("custom-accent-color")
    private val quickLessonGesture = booleanPreferencesKey("quick-lesson-gesture")
    private val homeTimetable = booleanPreferencesKey("home-timetable")
    private val homeAssignments = booleanPreferencesKey("home-assignments")
    private val silenceDuringLessons = booleanPreferencesKey("silence-during-lessons")
    private val homeAssignmentsFirst = booleanPreferencesKey("home-assignments-first")
    private val homeWidgetsKey = stringPreferencesKey("home-widgets")
    private val homeWidgetSizesKey = stringPreferencesKey("home-widget-sizes")
    private val schoolClassKey = stringPreferencesKey("school-class")
    private val studentNameKey = stringPreferencesKey("student-name")
    private val profileSetupCompleteKey = booleanPreferencesKey("profile-setup-complete")
    private val calculatorHistoryKey = stringPreferencesKey("calculator-history")
    private val awayDaysKey = stringPreferencesKey("away-days")
    private val data = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }
    val flow = data.map { preferences ->
        val legacy = buildList { if (preferences[homeTimetable] != false) add("schedule"); if (preferences[homeAssignments] != false) add("assignments") }
        val widgets = preferences[homeWidgetsKey]?.let(::decodeHomeWidgets) ?: (listOf("lesson") + legacy)
        val sizes = preferences[homeWidgetSizesKey]?.let(::decodeHomeWidgetSizes).orEmpty()
        Preferences(preferences[theme]?:"amoled",preferences[language]?:"system",preferences[motion]?:false,preferences[haptics]?:true,preferences[accent]?:0,preferences[quickLessonGesture]?:true,preferences[homeTimetable]?:true,preferences[homeAssignments]?:true,preferences[silenceDuringLessons]?:true,preferences[homeAssignmentsFirst]?:false,HomeWidgetIds.sanitize(widgets),preferences[schoolClassKey].orEmpty(),sizes,decodeAwayDays(preferences[awayDaysKey]),preferences[studentNameKey].orEmpty(),preferences[profileSetupCompleteKey]?:false,preferences[customAccentColor])
    }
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

    suspend fun save(p:Preferences) { store.edit { it[theme]=p.theme;it[language]=p.language;it[motion]=p.reducedMotion;it[haptics]=p.haptics;it[accent]=p.accent;p.customAccentColor?.let { color -> it[customAccentColor]=color } ?: it.remove(customAccentColor);it[quickLessonGesture]=p.quickLessonGesture;it[homeTimetable]=p.homeTimetable;it[homeAssignments]=p.homeAssignments;it[silenceDuringLessons]=p.silenceDuringLessons;it[homeAssignmentsFirst]=p.homeAssignmentsFirst;it[homeWidgetsKey]=JSONArray(HomeWidgetIds.sanitize(p.homeWidgets)).toString();it[homeWidgetSizesKey]=org.json.JSONObject().apply { HomeWidgetIds.all.forEach { id -> put(id, HomeWidgetSize.sanitize(p.homeWidgetSizes[id] ?: HomeWidgetSize.STANDARD)) } }.toString();it[schoolClassKey]=p.schoolClass.trim().uppercase().take(30);it[awayDaysKey]=JSONArray(p.awayDays.sorted()).toString();it[studentNameKey]=p.studentName.trim().take(60);it[profileSetupCompleteKey]=p.profileSetupComplete } }

    private fun decodeAwayDays(raw: String?): Set<Long> = runCatching {
        val json = JSONArray(raw ?: "[]")
        List(minOf(json.length(), 90)) { json.getLong(it) }.toSet()
    }.getOrDefault(emptySet())

    private fun decodeHomeWidgets(raw: String): List<String> = runCatching {
        val json = JSONArray(raw)
        List(minOf(json.length(), HomeWidgetIds.all.size)) { json.getString(it) }
    }.getOrDefault(HomeWidgetIds.defaults)

    private fun decodeHomeWidgetSizes(raw: String): Map<String, Int> = runCatching {
        val json = org.json.JSONObject(raw)
        HomeWidgetIds.all.mapNotNull { id ->
            if (json.has(id)) id to HomeWidgetSize.sanitize(json.optInt(id, HomeWidgetSize.STANDARD)) else null
        }.toMap()
    }.getOrDefault(emptyMap())
}

package app.lesson.ui

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.core.Preferences as StoredPreferences
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import java.io.IOException
import kotlinx.coroutines.flow.catch
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private val Context.lessonPreferences by preferencesDataStore(
    name = "lesson-settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)
object HomeWidgetIds {
    val all = listOf("clock", "lesson", "schedule", "assignments", "exams", "grades", "substitutions", "quick_ai", "lesscards", "notes", "ai_custom")
    val defaults = listOf("lesson", "schedule", "assignments")
    fun sanitize(values: List<String>): List<String> = values.filter { it in all }.distinct().take(all.size)
}

object HomeWidgetSize {
    const val COMPACT = 0
    const val STANDARD = 1
    const val EXPANDED = 2
    fun sanitize(value: Int): Int = value.coerceIn(COMPACT, EXPANDED)
}

enum class ExtraClassRepeat(val intervalDays: Int) {
    ONCE(0), WEEKLY(7), FORTNIGHTLY(14),
}

data class ExtraClassTime(
    val startMinute: Int,
    val endMinute: Int,
    val approximateStart: Boolean = false,
    val approximateEnd: Boolean = false,
) {
    init {
        require(startMinute in 0..1439 && endMinute in 1..1440 && endMinute > startMinute)
    }
}

data class ExtraClassEntry(
    val id: Long,
    val dateEpochDay: Long,
    val title: String,
    val startMinute: Int,
    val endMinute: Int,
    val location: String = "",
    val repeat: ExtraClassRepeat = ExtraClassRepeat.ONCE,
    val weeklyTimes: Map<Int, ExtraClassTime> = emptyMap(),
    val approximateStart: Boolean = false,
    val approximateEnd: Boolean = false,
) {
    init {
        require(id > 0 && dateEpochDay in -719162L..2932896L && title.isNotBlank() && title.length <= 100 &&
            startMinute in 0..1439 && endMinute in 1..1440 && endMinute > startMinute && location.length <= 100)
    }

    fun occursOn(day: Long): Boolean = timeOn(day) != null

    fun timeOn(day: Long): ExtraClassTime? {
        val elapsed = day - dateEpochDay
        if (elapsed < 0) return null
        if (repeat == ExtraClassRepeat.ONCE || weeklyTimes.isEmpty()) {
            if (elapsed != 0L && (repeat.intervalDays == 0 || elapsed % repeat.intervalDays != 0L)) return null
            return ExtraClassTime(startMinute, endMinute, approximateStart, approximateEnd)
        }
        val anchorWeekday = java.time.LocalDate.ofEpochDay(dateEpochDay).dayOfWeek.value
        val weekOffset = (elapsed + anchorWeekday - 1) / 7
        if (repeat == ExtraClassRepeat.FORTNIGHTLY && weekOffset % 2 != 0L) return null
        return weeklyTimes[java.time.LocalDate.ofEpochDay(day).dayOfWeek.value]
    }
}

internal fun ExtraClassRepeat.label(w: Words): String = when (this) {
    ExtraClassRepeat.ONCE -> w.t("Once", "Один раз", "O singură dată")
    ExtraClassRepeat.WEEKLY -> w.t("Every week", "Каждую неделю", "Săptămânal")
    ExtraClassRepeat.FORTNIGHTLY -> w.t("Every two weeks", "Раз в две недели", "La două săptămâni")
}

data class Preferences(val theme:String="amoled",val language:String="system",val reducedMotion:Boolean=false,val haptics:Boolean=true,val accent:Int=0,val quickLessonGesture:Boolean=true,val homeTimetable:Boolean=true,val homeAssignments:Boolean=true,val silenceDuringLessons:Boolean=true,val homeAssignmentsFirst:Boolean=false,val homeWidgets:List<String> = HomeWidgetIds.defaults,val schoolClass:String="",val homeWidgetSizes:Map<String,Int> = emptyMap(),val awayDays:Set<Long> = emptySet(),val studentName:String="",val profileSetupComplete:Boolean=false,val customAccentColor:Int?=null,val customHomeWidgetTitle:String="",val customHomeWidgetBody:String="",val extraClasses:List<ExtraClassEntry> = emptyList(), val gradeScale: Int = 10, val assignmentView: String = "")
class PreferencesStore(context:Context) {
    private val store = context.applicationContext.lessonPreferences

    companion object {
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
        private val customHomeWidgetTitleKey = stringPreferencesKey("custom-home-widget-title")
        private val customHomeWidgetBodyKey = stringPreferencesKey("custom-home-widget-body")
        private val assignmentViewKey = stringPreferencesKey("assignment-view")
        private val gradeScaleKey = intPreferencesKey("grade-scale")
        private val extraClassesKey = stringPreferencesKey("extra-classes")

        private val backupStrings = listOf(theme, language, homeWidgetsKey, homeWidgetSizesKey, schoolClassKey,
            studentNameKey, calculatorHistoryKey, awayDaysKey, customHomeWidgetTitleKey, customHomeWidgetBodyKey,
            assignmentViewKey, extraClassesKey)
        private val backupBooleans = listOf(motion, haptics, quickLessonGesture, homeTimetable, homeAssignments,
            silenceDuringLessons, homeAssignmentsFirst, profileSetupCompleteKey)
        private val backupInts = listOf(accent, customAccentColor, gradeScaleKey)

        internal fun validateBackupSettings(values: JSONObject) {
            decodeBackupSettings(values)
        }

        private fun decodeBackupSettings(values: JSONObject): StoredPreferences = mutablePreferencesOf().apply {
            restoreValues(values, backupStrings)
            restoreValues(values, backupBooleans)
            restoreValues(values, backupInts)
        }.toPreferences()

        private inline fun <reified T : Any> MutablePreferences.restoreValues(
            values: JSONObject, keys: List<StoredPreferences.Key<T>>,
        ) {
            for (key in keys) {
                if (!values.has(key.name)) continue
                val value = values.opt(key.name)
                require(value is T) { "Invalid backup setting type: ${key.name}" }
                this[key] = value
            }
        }
    }

    private val data = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }
    val flow = data.map { preferences ->
        val legacy = buildList { if (preferences[homeTimetable] != false) add("schedule"); if (preferences[homeAssignments] != false) add("assignments") }
        val widgets = preferences[homeWidgetsKey]?.let(::decodeHomeWidgets) ?: (listOf("lesson") + legacy)
        val sizes = preferences[homeWidgetSizesKey]?.let(::decodeHomeWidgetSizes).orEmpty()
        Preferences(preferences[theme]?:"amoled",preferences[language]?:"system",preferences[motion]?:false,preferences[haptics]?:true,preferences[accent]?:0,preferences[quickLessonGesture]?:true,preferences[homeTimetable]?:true,preferences[homeAssignments]?:true,preferences[silenceDuringLessons]?:true,preferences[homeAssignmentsFirst]?:false,HomeWidgetIds.sanitize(widgets),preferences[schoolClassKey].orEmpty(),sizes,decodeAwayDays(preferences[awayDaysKey]),preferences[studentNameKey].orEmpty(),preferences[profileSetupCompleteKey]?:false,preferences[customAccentColor],preferences[customHomeWidgetTitleKey].orEmpty(),preferences[customHomeWidgetBodyKey].orEmpty(),decodeExtraClasses(preferences[extraClassesKey]), gradeScale = if (preferences[gradeScaleKey] == 5) 5 else 10, assignmentView = preferences[assignmentViewKey].orEmpty())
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

    suspend fun saveProfile(name: String, schoolClass: String) {
        store.edit {
            it[studentNameKey] = name.trim().take(60)
            it[schoolClassKey] = schoolClass.trim().uppercase(java.util.Locale.ROOT).take(30)
            it[profileSetupCompleteKey] = true
        }
    }

    internal suspend fun backupSettings(): org.json.JSONObject {
        return org.json.JSONObject().apply {
            data.first().asMap().forEach { (key, value) -> put(key.name, value) }
        }
    }

    internal suspend fun restoreSettings(values: JSONObject) {
        val restored = decodeBackupSettings(values)
        store.updateData { restored }
    }

    suspend fun saveAssignmentView(view: String) { store.edit { it[assignmentViewKey] = view } }

    internal suspend fun saveAppearance(themeId: String? = null, accentIndex: Int? = null) {
        require(themeId == null || themeId in setOf("system", "light", "amoled"))
        require(accentIndex == null || accentIndex in SubjectColors.indices)
        require(themeId != null || accentIndex != null)
        store.edit { settings ->
            themeId?.let { settings[theme] = it }
            accentIndex?.let {
                settings[accent] = it
                settings.remove(customAccentColor)
            }
        }
    }

    suspend fun save(p:Preferences) { store.edit { it[gradeScaleKey]=if(p.gradeScale==5)5 else 10; it[theme]=p.theme;it[language]=p.language;it[motion]=p.reducedMotion;it[haptics]=p.haptics;it[accent]=p.accent;p.customAccentColor?.let { color -> it[customAccentColor]=color } ?: it.remove(customAccentColor);it[quickLessonGesture]=p.quickLessonGesture;it[homeTimetable]=p.homeTimetable;it[homeAssignments]=p.homeAssignments;it[silenceDuringLessons]=p.silenceDuringLessons;it[homeAssignmentsFirst]=p.homeAssignmentsFirst;it[homeWidgetsKey]=JSONArray(HomeWidgetIds.sanitize(p.homeWidgets)).toString();it[homeWidgetSizesKey]=org.json.JSONObject().apply { HomeWidgetIds.all.forEach { id -> put(id, HomeWidgetSize.sanitize(p.homeWidgetSizes[id] ?: HomeWidgetSize.STANDARD)) } }.toString();it[schoolClassKey]=p.schoolClass.trim().uppercase().take(30);it[awayDaysKey]=JSONArray(p.awayDays.sorted()).toString();it[studentNameKey]=p.studentName.trim().take(60);it[profileSetupCompleteKey]=p.profileSetupComplete;it[customHomeWidgetTitleKey]=p.customHomeWidgetTitle.trim().take(80);it[customHomeWidgetBodyKey]=p.customHomeWidgetBody.trim().take(500);it[extraClassesKey]=JSONArray(p.extraClasses.take(50).map(::encodeExtraClass)).toString() } }

    internal suspend fun replaceExtraClass(
        expected: ExtraClassEntry,
        replacement: ExtraClassEntry?,
        date: Long,
        allowed: () -> Boolean,
    ): Boolean {
        require(replacement == null || expected.id == replacement.id)
        var updated = false
        store.edit { settings ->
            val raw = settings[extraClassesKey]
            val current = decodeExtraClasses(raw).singleOrNull { it.id == expected.id }
            if (current != expected || date in decodeAwayDays(settings[awayDaysKey]) || !allowed()) return@edit
            val json = JSONArray(raw)
            val index = (0 until json.length()).single { json.getJSONObject(it).getLong("id") == expected.id }
            if (replacement != expected) {
                if (replacement == null) json.remove(index) else json.put(index, encodeExtraClass(replacement))
                settings[extraClassesKey] = json.toString()
            }
            updated = true
        }
        return updated
    }

    private fun encodeExtraClass(entry: ExtraClassEntry) = org.json.JSONObject()
        .put("id", entry.id).put("date", entry.dateEpochDay).put("title", entry.title)
        .put("start", entry.startMinute).put("end", entry.endMinute).put("location", entry.location)
        .put("repeat", entry.repeat.name).put("approxStart", entry.approximateStart).put("approxEnd", entry.approximateEnd)
        .put("weeklyTimes", org.json.JSONObject().apply {
            entry.weeklyTimes.forEach { (day, slot) ->
                put(day.toString(), org.json.JSONObject().put("start", slot.startMinute).put("end", slot.endMinute)
                    .put("approxStart", slot.approximateStart).put("approxEnd", slot.approximateEnd))
            }
        })

    private fun decodeAwayDays(raw: String?): Set<Long> = runCatching {
        val json = JSONArray(raw ?: "[]")
        List(minOf(json.length(), 90)) { json.getLong(it) }.toSet()
    }.getOrDefault(emptySet())

    private fun decodeExtraClasses(raw: String?): List<ExtraClassEntry> = runCatching {
        val json = JSONArray(raw ?: "[]")
        List(minOf(json.length(), 50)) { i ->
            val item = json.getJSONObject(i)
            val weekly = item.optJSONObject("weeklyTimes")
            val times = buildMap {
                for (day in 1..7) weekly?.optJSONObject(day.toString())?.let { slot ->
                    put(day, ExtraClassTime(slot.getInt("start"), slot.getInt("end"),
                        slot.optBoolean("approxStart"), slot.optBoolean("approxEnd")))
                }
            }
            ExtraClassEntry(item.getLong("id"), item.getLong("date"), item.getString("title"),
                item.getInt("start"), item.getInt("end"), item.optString("location"),
                ExtraClassRepeat.entries.firstOrNull { it.name == item.optString("repeat") } ?: ExtraClassRepeat.ONCE,
                times, item.optBoolean("approxStart"), item.optBoolean("approxEnd"))
        }
            .sortedWith(compareBy<ExtraClassEntry> { it.dateEpochDay }.thenBy { it.startMinute })
    }.getOrDefault(emptyList())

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

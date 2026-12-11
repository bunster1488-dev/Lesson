package app.lesson.system

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import app.lesson.ui.Preferences
import app.lesson.ui.SubjectColors
import androidx.room.withTransaction
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.ScheduleChangeResolver
import app.lesson.ui.PreferencesStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** The normal Lesson database is the only source for the seven dated days. */
object WearScheduleSync {
    fun syncIfEnabled(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (app.packageName == WearBridgeProvider.MAIN && WearBridgeProvider.enabled(app)) {
            WearBridgeProvider.refreshCompanion(app, force)
        } else if (app.packageName == WearBridgeProvider.COMPANION) {
            WearScheduleWorker.refresh(app, force)
        }
    }

    internal suspend fun snapshot(context: Context, preferences: Preferences? = null): String {
        val db = LessonDatabase.get(context)
        val prefs = preferences ?: PreferencesStore(context).flow.first()
        val allowEdits = WearScheduleEdit.enabled(context)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return db.withTransaction {
            val dao = db.dao()
            val timetable = LessonTimetable.index(dao.allLessons())
            val subjects = dao.allSubjects()
            val subjectsById = subjects.associateBy { it.id }
            val closures = dao.allLessonDayClosures().mapTo(mutableSetOf()) { it.epochDay }
            closures.addAll(prefs.awayDays)
            val overrides = dao.allTemporaryBellOverrides().associateBy { it.epochDay }
            val changes = dao.allScheduleChanges()
            val changesByDay = changes.groupBy { it.epochDay }
            val protectedDays = protectedEditWeekdays(today, prefs.schoolClass, changes)
            val days = JSONArray()
            repeat(7) { offset ->
                val date = today.plusDays(offset.toLong())
                val day = date.toEpochDay()
                val editLock = when {
                    day in closures -> "closed"
                    day in overrides -> "bells"
                    date.dayOfWeek.value in protectedDays -> "changes"
                    else -> null
                }
                val editable = allowEdits && editLock == null
                val extraEditable = allowEdits && day !in closures
                val independentExtraEdits = extraEditable && !editable
                val base = timetable.lessonsOn(date, day in closures, overrides[day])
                val effective = ScheduleChangeResolver.effective(base, subjects, date, prefs.schoolClass, changesByDay[day].orEmpty())
                val school = effective.lessons.map { lesson ->
                    val subject = effective.replacementSubjectsByLessonId[lesson.id]
                        ?: subjectsById[lesson.subjectId]
                    Entry(subject?.name.orEmpty(), lesson.room, lesson.startMinute,
                        lesson.startMinute + lesson.durationMinutes, color = subject?.color,
                        change = when {
                            lesson.id in effective.replacementSubjectsByLessonId -> "replacement"
                            lesson.id in effective.changedLessonIds -> "room"
                            else -> null
                        }, editId = lesson.id.toString().takeIf { editable && lesson.id !in effective.changedLessonIds },
                        repeat = lesson.recurrence.name)
                }
                val extra = prefs.extraClasses.mapNotNull { entry ->
                    val time = entry.timeOn(day) ?: return@mapNotNull null
                    Entry(entry.title, entry.location, time.startMinute, time.endMinute,
                        extra = true, approximateStart = time.approximateStart, approximateEnd = time.approximateEnd,
                        extraEditId = entry.id.toString().takeIf { extraEditable },
                        extraRepeat = entry.repeat.name, independentExtraEdit = independentExtraEdits)
                }
                val entries = JSONArray()
                val rows = (school + extra).sortedWith(compareBy<Entry> { it.start }.thenBy { it.extra })
                check(rows.size <= 74)
                rows.forEachIndexed { index, row -> entries.put(row.asJson(index + 1)) }
                days.put(JSONObject().put("date", date.toString()).put("lessons", entries).apply {
                    if (day in closures) put("closed", true)
                    editLock?.let { put("editLock", it) }
                    if (editable) put("editable", true)
                    if (independentExtraEdits) put("extraEditable", true)
                    val changesForWear = changeSummary(effective.appliedChanges, base.size)
                    if (changesForWear.length() > 0) put("changes", changesForWear)
                })
            }
            val body = JSONObject().put("date", today.toString()).put("timezone", zone.id)
                .put("accent", rgb(accent(context, prefs)))
                .put("appearance", appearance(prefs, context.resources.configuration))
                .put("scheduleEdit", allowEdits)
                .put("extraDelete", allowEdits)
                .put("days", days)
            body.toString().also { check(it.length <= WearScheduleWire.MAX_SNAPSHOT_CHARS) }
        }
    }

    /** Date-specific changes use original slot numbers; a recurring edit must not retarget them. */
    internal fun protectedEditWeekdays(today: LocalDate, schoolClass: String, changes: List<ScheduleChangeEntity>): Set<Int> {
        val selected = schoolClass.trim()
        if (selected.isEmpty()) return emptySet()
        return changes.asSequence().filter { it.epochDay >= today.toEpochDay() && it.className.trim().equals(selected, true) }
            .map { LocalDate.ofEpochDay(it.epochDay).dayOfWeek.value }.toSet()
    }


    private data class Entry(
        val subject: String, val room: String, val start: Int, val end: Int,
        val color: Int? = null, val extra: Boolean = false,
        val approximateStart: Boolean = false, val approximateEnd: Boolean = false, val change: String? = null,
        val editId: String? = null, val repeat: String? = null,
        val extraEditId: String? = null, val extraRepeat: String? = null, val independentExtraEdit: Boolean = false,
    ) {
        fun asJson(number: Int) = JSONObject()
            .put("subject", WearScheduleWire.shortText(subject, 40).ifBlank { "—" })
            .put("room", WearScheduleWire.shortText(room, 16))
            .put("start", start).put("end", end).put("number", number)
            .apply {
                color?.let { put("color", rgb(it)) }
                if (extra) put("extra", true)
                if (approximateStart) put("approxStart", true)
                if (approximateEnd) put("approxEnd", true)
                change?.let { put("change", it) }
                editId?.let {
                    put("editId", it)
                    put("repeat", repeat)
                }
                extraEditId?.let {
                    if (independentExtraEdit) {
                        // Older RPKs reject the original edit handle on a day with school edits locked.
                        put("extraEdit", JSONObject().put("id", it).put("repeat", extraRepeat))
                    } else {
                        put("extraEditId", it)
                        put("extraRepeat", extraRepeat)
                    }
                }
            }
    }

    internal fun changeSummary(changes: List<ScheduleChangeEntity>, baseCount: Int): JSONArray = JSONArray().apply {
        var cancelledThrough = 0
        for (change in changes.associateBy { it.lessonNumber }.values.sortedBy { it.lessonNumber }) {
            val from = change.lessonNumber
            if (from > baseCount || from <= cancelledThrough) continue
            val kind = when (change.kind) {
                "REPLACEMENT" -> "replacement"
                "ROOM_CHANGE" -> "room"
                "CANCELLED" -> "cancelled"
                "HOME" -> "home"
                else -> continue
            }
            val to = if (kind == "cancelled") change.throughLessonNumber.coerceAtMost(baseCount) else from
            put(JSONObject().put("kind", kind).put("from", from).put("to", to))
            if (kind == "cancelled") cancelledThrough = to
            if (kind == "home") break
        }
    }

    internal fun appearance(prefs: Preferences, configuration: Configuration): JSONObject {
        val dark = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val theme = when (prefs.theme) {
            "amoled" -> "amoled"
            "system" -> if (dark) "dark" else "light"
            else -> "light"
        }
        val language = prefs.language.takeUnless { it == "system" } ?: configuration.locales[0].language
        return JSONObject().put("theme", theme).put("language", language.takeIf { it in setOf("ru", "ro", "en") } ?: "en")
            .put("reducedMotion", prefs.reducedMotion)
    }

    private fun rgb(color: Int) = "#" + (color and 0xFFFFFF).toString(16).padStart(6, '0')

    private fun accent(context: Context, prefs: Preferences): Int {
        prefs.customAccentColor?.let { return it }
        val dark = prefs.theme == "amoled" || prefs.theme == "system" &&
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (prefs.accent == 0 && Build.VERSION.SDK_INT >= 31) {
            return (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary.toArgb()
        }
        if (dark) return SubjectColors[prefs.accent.coerceIn(0, SubjectColors.lastIndex)].toArgb()
        val light = intArrayOf(0xFF262628.toInt(), 0xFF385F22.toInt(), 0xFF315BA8.toInt(), 0xFF855000.toInt(),
            0xFF7642AD.toInt(), 0xFF9E3858.toInt(), 0xFF006C60.toInt())
        return light[prefs.accent.coerceIn(light.indices)]
    }
}

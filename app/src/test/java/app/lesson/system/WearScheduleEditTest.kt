package app.lesson.system

import android.content.Context
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonEntity
import app.lesson.data.LessonRecurrence
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.SubjectEntity
import app.lesson.data.TemporaryBellOverrideEntity
import app.lesson.ui.ExtraClassEntry
import app.lesson.ui.ExtraClassRepeat
import app.lesson.ui.ExtraClassTime
import app.lesson.ui.PreferencesStore
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearScheduleEditTest {
    private fun edit(action: String) = JSONObject()
        .put("schemaVersion", 1).put("messageType", "SCHEDULE_EDIT")
        .put("messageId", "11111111-2222-4333-8444-555555555555")
        .put("date", "2026-12-05").put("checksum", "9a0b5e7e").put("action", action)

    private fun JSONObject.decode() = WearScheduleEdit.decode(toString().toByteArray())

    @Test fun validatesExactFieldsAndTimeRanges() {
        val request = edit("UPDATE").put("row", "75").put("subject", "Новая математика")
            .put("start", 480).put("end", 525)
        assertEquals("Новая математика", request.decode()?.subject)
        assertEquals(WearScheduleEdit.Action.UPDATE, request.decode()?.action)
        assertNull(JSONObject(request.toString()).put("end", 460).decode())
        assertNull(JSONObject(request.toString()).put("start", "480").decode())
        assertNull(JSONObject(request.toString()).put("subject", "invalid\nname").decode())
        assertNull(JSONObject(request.toString()).put("room", "foreign field").decode())
        assertNull(JSONObject(request.toString()).put("date", "2026-02-30").decode())
        assertNull(edit("DELETE").put("row", "0").decode())
        assertEquals(WearScheduleEdit.Action.DELETE_EXTRA, edit("DELETE_EXTRA").put("row", "75").decode()?.action)
        assertNull(edit("DELETE_EXTRA").put("row", "75").put("start", 480).decode())
        assertNull(edit("SWAP").put("row", "15").put("other", "15").decode())
        assertEquals(WearScheduleEdit.Action.MOVE, edit("MOVE").put("row", "15").put("other", "17").decode()?.action)
        assertNull(edit("MOVE").put("row", "15").put("other", "15").decode())
        assertEquals(0xFFBCED8F.toInt(), edit("COLOR").put("row", "15").put("color", "#BCED8F").decode()?.color)
        assertNull(edit("COLOR").put("row", "15").put("color", "#000000").decode())
        assertNull(edit("COLOR").put("row", "15").put("color", "#BCED8F").put("subject", "other").decode())
        val timeOnly = edit("UPDATE").put("row", "75").put("start", 480).put("end", 525).decode()
        assertEquals(WearScheduleEdit.Action.UPDATE, timeOnly?.action)
        assertNull(timeOnly?.subject)
        val valid = edit("DELETE").put("row", "75").toString()
        val conflicting = valid.dropLast(1) + ",\"row\":\"80\"}"
        val conflictingAction = valid.dropLast(1) + ",\"action\":\"ADD\"}"
        assertNull(WearScheduleEdit.decode(conflicting.toByteArray()))
        assertNull(WearScheduleEdit.decode(conflictingAction.toByteArray()))
        assertNull(WearScheduleEdit.decode((valid + "[]").toByteArray()))
    }

    @Test fun preservesOnlyActualDateScopedReplacementMetadata() {
        val summaries = WearScheduleSync.changeSummary(listOf(
            ScheduleChangeEntity(epochDay = 0L, className = "8A", lessonNumber = 1, throughLessonNumber = 2,
                kind = "CANCELLED", sourceText = "private note"),
            ScheduleChangeEntity(epochDay = 0L, className = "8A", lessonNumber = 2, kind = "ROOM_CHANGE", room = "12"),
            ScheduleChangeEntity(epochDay = 0L, className = "8A", lessonNumber = 3, kind = "REPLACEMENT"),
            ScheduleChangeEntity(epochDay = 0L, className = "8A", lessonNumber = 4, kind = "HOME"),
            ScheduleChangeEntity(epochDay = 0L, className = "8A", lessonNumber = 5, kind = "ROOM_CHANGE"),
        ), baseCount = 5)
        assertEquals(listOf("cancelled", "replacement", "home"),
            (0 until summaries.length()).map { summaries.getJSONObject(it).getString("kind") })
        assertEquals(2, summaries.getJSONObject(0).getInt("to"))
        assertEquals(setOf("kind", "from", "to"), summaries.getJSONObject(0).keys().asSequence().toSet())
    }

    @Test fun recurringEditsDoNotRetargetUpcomingSubstitutionsByPosition() {
        val today = LocalDate.of(2026, 12, 5)
        val upcoming = today.plusDays(9)
        val relevant = ScheduleChangeEntity(epochDay = upcoming.toEpochDay(), className = " 8A ", lessonNumber = 2,
            kind = "REPLACEMENT")
        val unrelated = listOf(relevant.copy(className = "8B", epochDay = upcoming.plusDays(1).toEpochDay()),
            relevant.copy(epochDay = today.minusDays(1).toEpochDay()))
        assertEquals(setOf(upcoming.dayOfWeek.value), WearScheduleSync.protectedEditWeekdays(today, "8a", unrelated + relevant))
    }

    @Test fun editsPersistInOrdinaryLessonsAndRejectAReplayAgainstTheOldSnapshot() = runBlocking(Dispatchers.IO) {
        val app: Context = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        preferences.edit().putBoolean("schedule", true).putBoolean("schedule-edit", true).commit()
        val db = LessonDatabase.get(app)
        db.clearAllTables()
        try {
            val dao = db.dao()
            val date = LocalDate.now()
            val weekday = date.dayOfWeek.value
            val algebra = dao.upsertSubject(SubjectEntity(name = "Алгебра"))
            val original = dao.upsertLesson(LessonEntity(subjectId = algebra, dayOfWeek = weekday, startMinute = 480))
            suspend fun request(action: WearScheduleEdit.Action) = WearScheduleEdit.Request(
                id = "11111111-2222-4333-8444-555555555555", checksum = WearScheduleWire.checksum(WearScheduleSync.snapshot(app)),
                date = date, action = action,
            )
            val add = request(WearScheduleEdit.Action.ADD).copy(subject = "История", start = 535, end = 570)
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, add))
            assertEquals(WearScheduleEdit.Status.STALE, WearScheduleEdit.apply(app, add))
            val added = dao.allLessons().single { it.id != original }
            val update = request(WearScheduleEdit.Action.UPDATE).copy(
                row = original.toString(), subject = "Геометрия", start = 470, end = 505)
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, update))
            assertEquals("Геометрия", dao.allSubjects().single { it.id == dao.allLessons().first { row -> row.id == original }.subjectId }.name)
            val swap = request(WearScheduleEdit.Action.SWAP).copy(row = original.toString(), other = added.id.toString())
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, swap))
            assertEquals(535, dao.allLessons().single { it.id == original }.startMinute)
            val cut = request(WearScheduleEdit.Action.DELETE).copy(row = added.id.toString())
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, cut))
            assertEquals(listOf(original), dao.allLessons().map { it.id })
        } finally {
            preferences.edit().remove("schedule").remove("schedule-edit").commit()
            db.clearAllTables()
        }
    }

    @Test fun positionMovesShiftInterveningLessonsAndLeaveDatedOverridesProtected() = runBlocking(Dispatchers.IO) {
        val app: Context = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        preferences.edit().putBoolean("schedule", true).remove("schedule-edit").commit()
        val db = LessonDatabase.get(app)
        db.clearAllTables()
        try {
            val dao = db.dao()
            val date = LocalDate.now()
            val weekday = date.dayOfWeek.value
            val title = "A subject whose full name is longer than the band display limit"
            val subject = dao.upsertSubject(SubjectEntity(name = title))
            val first = dao.upsertLesson(LessonEntity(subjectId = subject, dayOfWeek = weekday,
                startMinute = 480, durationMinutes = 35, room = "12", teacher = "Teacher"))
            val second = dao.upsertLesson(LessonEntity(subjectId = subject, dayOfWeek = weekday,
                startMinute = 540, durationMinutes = 40))
            val third = dao.upsertLesson(LessonEntity(subjectId = subject, dayOfWeek = weekday,
                startMinute = 600, durationMinutes = 50))
            val disabled = WearScheduleSync.snapshot(app)
            val disabledDay = JSONObject(disabled).getJSONArray("days").getJSONObject(0)
            assertEquals(false, JSONObject(disabled).getBoolean("scheduleEdit"))
            assertEquals(false, disabledDay.optBoolean("editable"))
            preferences.edit().putBoolean("schedule-edit", true).commit()

            suspend fun request(action: WearScheduleEdit.Action) = WearScheduleEdit.Request(
                id = "88888888-2222-4333-8444-555555555555", checksum = WearScheduleWire.checksum(WearScheduleSync.snapshot(app)),
                date = date, action = action, row = first.toString(),
            )
            val move = request(WearScheduleEdit.Action.MOVE).copy(other = third.toString())
            assertEquals(false, move.checksum == WearScheduleWire.checksum(disabled))
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, move))
            assertEquals(WearScheduleEdit.Status.STALE, WearScheduleEdit.apply(app, move))
            val moved = dao.allLessons().sortedBy { it.startMinute }
            assertEquals(listOf(second, third, first), moved.map { it.id })
            assertEquals(listOf(480, 540, 600), moved.map { it.startMinute })
            assertEquals(listOf(35, 40, 50), moved.map { it.durationMinutes })
            assertEquals("12", moved.last().room)
            assertEquals("Teacher", moved.last().teacher)

            val timeOnly = request(WearScheduleEdit.Action.UPDATE).copy(start = 605, end = 640)
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, timeOnly))
            assertEquals(subject, dao.allLessons().first { it.id == first }.subjectId)
            assertEquals(title, dao.allSubjects().single().name)

            dao.upsertTemporaryBellOverrides(listOf(TemporaryBellOverrideEntity(date.toEpochDay(), 30, 5)))
            val protected = JSONObject(WearScheduleSync.snapshot(app)).getJSONArray("days").getJSONObject(0)
            assertEquals("bells", protected.getString("editLock"))
            assertEquals(false, protected.optBoolean("editable"))
            assertEquals(WearScheduleEdit.Status.CONFLICT,
                WearScheduleEdit.apply(app, request(WearScheduleEdit.Action.MOVE).copy(other = second.toString())))
        } finally {
            preferences.edit().remove("schedule").remove("schedule-edit").commit()
            db.clearAllTables()
        }
    }

    @Test fun positionMoveChecksTheOtherAlternatingWeekForConflicts() = runBlocking(Dispatchers.IO) {
        val app: Context = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        preferences.edit().putBoolean("schedule", true).putBoolean("schedule-edit", true).commit()
        val db = LessonDatabase.get(app)
        db.clearAllTables()
        try {
            val dao = db.dao()
            val date = LocalDate.now()
            val currentWeek = LessonTimetable.alternatingWeek(date)
            val otherWeek = if (currentWeek == LessonRecurrence.WEEK_A) LessonRecurrence.WEEK_B else LessonRecurrence.WEEK_A
            val subject = dao.upsertSubject(SubjectEntity(name = "Алгебра"))
            val weekly = LessonEntity(subjectId = subject, dayOfWeek = date.dayOfWeek.value, startMinute = 480)
            val first = dao.upsertLesson(weekly)
            val second = dao.upsertLesson(weekly.copy(startMinute = 540, recurrence = currentWeek))
            dao.upsertLesson(weekly.copy(startMinute = 540, recurrence = otherWeek))
            val before = dao.allLessons()
            val request = WearScheduleEdit.Request(
                id = "88888888-2222-4333-8444-555555555555", checksum = WearScheduleWire.checksum(WearScheduleSync.snapshot(app)),
                date = date, action = WearScheduleEdit.Action.MOVE, row = first.toString(), other = second.toString(),
            )
            assertEquals(WearScheduleEdit.Status.CONFLICT, WearScheduleEdit.apply(app, request))
            assertEquals(before, dao.allLessons())
        } finally {
            preferences.edit().remove("schedule").remove("schedule-edit").commit()
            db.clearAllTables()
        }
    }

    @Test fun subjectColorChangesSharedRowsOnlyAfterOptInAndAcceptsDefaultReset() = runBlocking(Dispatchers.IO) {
        val app: Context = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        preferences.edit().putBoolean("schedule", true).remove("schedule-edit").commit()
        val db = LessonDatabase.get(app)
        db.clearAllTables()
        try {
            val dao = db.dao()
            val today = LocalDate.now()
            val title = SubjectEntity(name = "Biology")
            val subject = dao.upsertSubject(title)
            val unrelated = dao.upsertSubject(SubjectEntity(name = "Art"))
            val row = dao.upsertLesson(LessonEntity(subjectId = subject, dayOfWeek = today.dayOfWeek.value,
                startMinute = 480, room = "24"))
            val followingDay = today.plusDays(1).dayOfWeek.value
            dao.upsertLesson(LessonEntity(subjectId = subject, dayOfWeek = followingDay, startMinute = 480))
            dao.upsertLesson(LessonEntity(subjectId = unrelated, dayOfWeek = followingDay, startMinute = 540))
            val lessons = dao.allLessons()
            val green = "#BCED8F"
            suspend fun request(color: String): WearScheduleEdit.Request = checkNotNull(
                edit("COLOR").put("date", today.toString()).put("row", row.toString())
                    .put("checksum", WearScheduleWire.checksum(WearScheduleSync.snapshot(app))).put("color", color).decode(),
            )
            assertEquals(WearScheduleEdit.Status.DISABLED, WearScheduleEdit.apply(app, request(green)))
            preferences.edit().putBoolean("schedule-edit", true).commit()
            val change = request(green)
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, change))
            assertEquals(WearScheduleEdit.Status.STALE, WearScheduleEdit.apply(app, change))
            assertEquals(lessons, dao.allLessons())
            val days = JSONObject(WearScheduleSync.snapshot(app)).getJSONArray("days")
            assertEquals("#bced8f", days.getJSONObject(0).getJSONArray("lessons").getJSONObject(0).getString("color"))
            assertEquals("#bced8f", days.getJSONObject(1).getJSONArray("lessons").getJSONObject(0).getString("color"))
            assertEquals("#e7e7e9", days.getJSONObject(1).getJSONArray("lessons").getJSONObject(1).getString("color"))
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, request("#E7E7E9")))
            assertEquals(title.copy(id = subject), dao.allSubjects().first { it.id == subject })
        } finally {
            preferences.edit().remove("schedule").remove("schedule-edit").commit()
            db.clearAllTables()
        }
    }

    @Test fun extraClassEditChangesOnlyItsSelectedWeekdayAndPersistsTheSeriesName() = runBlocking(Dispatchers.IO) {
        val app: Context = RuntimeEnvironment.getApplication()
        val permissions = app.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
        val store = PreferencesStore(app)
        val original = store.flow.first()
        val db = LessonDatabase.get(app)
        val today = LocalDate.now()
        val next = today.plusDays(1)
        val firstSlot = ExtraClassTime(900, 960, approximateEnd = true)
        val nextSlot = ExtraClassTime(960, 1005, approximateStart = true)
        val entry = ExtraClassEntry(77L, today.toEpochDay(), "Piano", firstSlot.startMinute, firstSlot.endMinute,
            location = "Studio", repeat = ExtraClassRepeat.WEEKLY,
            weeklyTimes = mapOf(today.dayOfWeek.value to firstSlot, next.dayOfWeek.value to nextSlot))
        permissions.edit().putBoolean("schedule", true).putBoolean("schedule-edit", true).commit()
        db.clearAllTables()
        try {
            store.save(original.copy(extraClasses = listOf(entry)))
            val subject = db.dao().upsertSubject(SubjectEntity(name = "Math"))
            db.dao().upsertLesson(LessonEntity(id = entry.id, subjectId = subject, dayOfWeek = today.dayOfWeek.value, startMinute = 480))
            val ordinary = db.dao().allLessons()
            val body = WearScheduleSync.snapshot(app)
            val extra = JSONObject(body).getJSONArray("days").getJSONObject(0).getJSONArray("lessons").getJSONObject(1)
            assertEquals("77", extra.getString("extraEditId"))
            assertEquals(false, extra.has("editId"))
            val request = checkNotNull(edit("UPDATE_EXTRA").put("date", today.toString())
                .put("row", extra.getString("extraEditId")).put("checksum", WearScheduleWire.checksum(body))
                .put("subject", "Music").put("start", 915).put("end", 975).decode())
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, request))
            assertEquals(WearScheduleEdit.Status.STALE, WearScheduleEdit.apply(app, request))
            val updated = PreferencesStore(app).flow.first().extraClasses.single()
            assertEquals("Music", updated.title)
            assertEquals("Studio", updated.location)
            assertEquals(firstSlot.copy(startMinute = 915, endMinute = 975), updated.timeOn(today.toEpochDay()))
            assertEquals(nextSlot, updated.timeOn(next.toEpochDay()))
            assertEquals(ordinary, db.dao().allLessons())

            suspend fun mixedDay() = WearScheduleSync.snapshot(app).let { snapshot ->
                snapshot to JSONObject(snapshot).getJSONArray("days").getJSONObject(0)
            }
            db.dao().upsertTemporaryBellOverrides(listOf(TemporaryBellOverrideEntity(today.toEpochDay(), 30, 5)))
            val (locked, lockedDay) = mixedDay()
            assertEquals("bells", lockedDay.getString("editLock"))
            assertEquals(false, lockedDay.optBoolean("editable"))
            assertEquals(true, lockedDay.optBoolean("extraEditable"))
            val lessons = lockedDay.getJSONArray("lessons")
            assertEquals(false, lessons.getJSONObject(0).has("editId"))
            assertEquals("77", lessons.getJSONObject(1).getJSONObject("extraEdit").getString("id"))
            assertEquals(false, lessons.getJSONObject(1).has("extraEditId"))
            val lockedRequest = request.copy(checksum = WearScheduleWire.checksum(locked), subject = "Strings")
            assertEquals(WearScheduleEdit.Status.CONFLICT,
                WearScheduleEdit.apply(app, lockedRequest.copy(action = WearScheduleEdit.Action.UPDATE)))
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, lockedRequest))
            assertEquals(WearScheduleEdit.Status.STALE, WearScheduleEdit.apply(app, lockedRequest))
            assertEquals(ordinary, db.dao().allLessons())

            val current = store.flow.first()
            store.save(current.copy(awayDays = current.awayDays + today.toEpochDay()))
            val (closed, closedDay) = mixedDay()
            assertEquals(true, closedDay.getBoolean("closed"))
            assertEquals(false, closedDay.optBoolean("extraEditable"))
            assertEquals(false, closedDay.getJSONArray("lessons").getJSONObject(0).has("extraEdit"))
            assertEquals(WearScheduleEdit.Status.CONFLICT, WearScheduleEdit.apply(app,
                lockedRequest.copy(checksum = WearScheduleWire.checksum(closed), subject = "Blocked")))
            assertEquals(false, store.replaceExtraClass(current.extraClasses.single(),
                current.extraClasses.single().copy(title = "Blocked"), today.toEpochDay()) { true })
            assertEquals("Strings", store.flow.first().extraClasses.single().title)

            store.save(current)
            val deleteBody = WearScheduleSync.snapshot(app)
            assertEquals(true, JSONObject(deleteBody).getBoolean("extraDelete"))
            val delete = checkNotNull(edit("DELETE_EXTRA").put("date", today.toString()).put("row", "77")
                .put("checksum", WearScheduleWire.checksum(deleteBody)).decode())
            assertEquals(WearScheduleEdit.Status.SAVED, WearScheduleEdit.apply(app, delete))
            assertEquals(WearScheduleEdit.Status.STALE, WearScheduleEdit.apply(app, delete))
            assertEquals(emptyList<ExtraClassEntry>(), store.flow.first().extraClasses)
            assertEquals(ordinary, db.dao().allLessons())
        } finally {
            permissions.edit().remove("schedule").remove("schedule-edit").commit()
            store.save(original)
            db.clearAllTables()
        }
    }
}

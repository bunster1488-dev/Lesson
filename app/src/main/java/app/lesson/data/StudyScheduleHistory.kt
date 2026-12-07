package app.lesson.data

import android.content.Context
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.withTransaction
import app.lesson.ai.SmartTodayStore
import app.lesson.ui.Preferences
import app.lesson.ui.PreferencesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Entity(tableName = "study_schedule_history")
data class StudyScheduleHistoryEntity(@PrimaryKey val epochDay: Long, val schedule: String) {
    init {
        require(epochDay in MIN_HOMEWORK_DUE_DAY..MAX_HOMEWORK_DUE_DAY)
        require(schedule.length <= 300_000)
    }
}

internal object StudyScheduleHistory {
    fun capture(day: StudySchoolDay) = StudyScheduleHistoryEntity(day.date.toEpochDay(), JSONObject()
        .put("lessons", JSONArray(day.lessons.map { lesson ->
            range(lesson.time).put("subjectId", lesson.subjectId)
                .put("subject", lesson.subject)
        }))
        .put("cancelled", JSONArray(day.cancelledSlots.map(::range)))
        .put("extras", JSONArray(day.extras.map(::range)))
        .toString())

    fun read(entity: StudyScheduleHistoryEntity): StudySchoolDay {
        val root = JSONObject(entity.schedule)
        val lessons = rows(root, "lessons") { row ->
            val id = when (val value = row.opt("subjectId")) {
                null, JSONObject.NULL -> null
                is Int -> value.toLong()
                is Long -> value
                else -> error("Invalid historical subject ID")
            }
            require(id == null || id > 0)
            val label = row.get("subject") as? String ?: error("Invalid historical subject name")
            require(label.length <= 200)
            StudySchoolLesson(readRange(row), id, label)
        }
        return StudySchoolDay(
            LocalDate.ofEpochDay(entity.epochDay), lessons,
            rows(root, "cancelled", ::readRange), rows(root, "extras", ::readRange),
        )
    }

    private fun range(interval: StudyMinutes) = JSONObject().put("start", interval.start).put("end", interval.end)

    private fun readRange(row: JSONObject) = StudyMinutes(
        row.get("start") as? Int ?: error("Invalid historical start minute"),
        row.get("end") as? Int ?: error("Invalid historical end minute"),
    )

    private fun <T> rows(root: JSONObject, key: String, readRow: (JSONObject) -> T): List<T> {
        val array = root.getJSONArray(key)
        require(array.length() <= 5_000)
        return List(array.length()) { readRow(array.getJSONObject(it)) }
    }
}

internal class StudyAnalyticsRepository(context: Context) {
    private val app = context.applicationContext
    private val database = LessonDatabase.get(app)
    private val dao = database.dao()

    suspend fun captureToday() {
        val today = LocalDate.now()
        val epochDay = today.toEpochDay()
        val prefs = PreferencesStore(app).flow.first()
        database.withTransaction {
            val latest = dao.latestStudyScheduleDay()
            if (latest != null && latest > epochDay) return@withTransaction
            val snapshot = StudyScheduleHistory.capture(effective(prefs).on(today))
            if (LocalDate.now() == today && dao.studyScheduleForDay(epochDay) != snapshot) {
                dao.saveStudySchedule(snapshot)
            }
        }
    }

    suspend fun schoolTime(dates: ClosedRange<LocalDate>, now: LocalDateTime): SchoolTimeSummary {
        val prefs = PreferencesStore(app).flow.first()
        val (records, effective) = database.withTransaction {
            dao.studySchedules(dates.start.toEpochDay(), dates.endInclusive.toEpochDay()) to effective(prefs)
        }
        return withContext(Dispatchers.Default) {
            val history = records
                .mapNotNull { runCatching { StudyScheduleHistory.read(it) }.getOrNull() }
            StudyTime.period(dates, now, history, effective)
        }
    }

    suspend fun homeTime(dates: ClosedRange<LocalDate>, zone: ZoneId = ZoneId.systemDefault()): HomeTimeSummary {
        val sessions = SmartTodayStore(app).load()
        return withContext(Dispatchers.Default) {
            HomeStudyTime.summarize(listOfNotNull(sessions.run) + sessions.history, dates, zone)
        }
    }

    private suspend fun effective(prefs: Preferences) = EffectiveStudySchedule(
        dao.allLessons(), dao.allSubjects(), dao.allLessonDayClosures().map { it.epochDay }.toSet() + prefs.awayDays,
        dao.allTemporaryBellOverrides().associateBy(TemporaryBellOverrideEntity::epochDay), dao.allScheduleChanges(),
        prefs.schoolClass, prefs.extraClasses,
    )
}

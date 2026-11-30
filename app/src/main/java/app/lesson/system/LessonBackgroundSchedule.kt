package app.lesson.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import app.lesson.data.LessonContextState
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonEntity
import app.lesson.data.LessonTimetable
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.util.Locale

/** One alarm at the next timetable boundary; Android's chronometer ticks without waking Lesson. */
object LessonBackgroundSchedule {
    private const val ACTION = "app.lesson.action.REFRESH_LIVE_UPDATE"
    private const val REQUEST = 4110

    fun scheduleNext(
        context: Context,
        lessons: List<LessonEntity>,
        closedDays: Set<Long>,
        temporaryOverrides: Map<Long, app.lesson.data.TemporaryBellOverrideEntity> = emptyMap(),
        now: LocalDateTime = LocalDateTime.now()
    ): Long? {
        val boundary = nextBoundaryMillis(lessons, closedDays, now, temporaryOverrides)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = pendingIntent(context)
        alarms.cancel(pending)
        if (boundary != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, boundary, pending)
            } else {
                // Battery-friendly fallback: Android may defer it while in deep idle.
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, boundary, pending)
            }
        }
        return boundary
    }

    internal fun nextBoundaryMillis(
        lessons: List<LessonEntity>,
        closedDays: Set<Long>,
        now: LocalDateTime,
        temporaryOverrides: Map<Long, app.lesson.data.TemporaryBellOverrideEntity> = emptyMap()
    ): Long? {
        return LessonTimetable.nextBoundary(lessons, closedDays, now, temporaryOverrides)?.let {
            it.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }

    internal fun pendingIntent(context: Context) = PendingIntent.getBroadcast(
        context.applicationContext,
        REQUEST,
        Intent(context, LessonScheduleReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    internal suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val dao = LessonDatabase.get(app).dao()
        val lessons = dao.allLessons()
        val closedDays = dao.allLessonDayClosures().mapTo(mutableSetOf()) { it.epochDay }
        val temporaryOverrides = dao.allTemporaryBellOverrides().associateBy { it.epochDay }
        val subjects = dao.allSubjects()
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val day = LessonTimetable.lessonsOn(lessons, today, today.toEpochDay() in closedDays, temporaryOverrides[today.toEpochDay()])
        val state = LessonTimetable.contextState(day, now.hour * 60 + now.minute)
        val settings = PreferencesStore(app).flow.first()
        val words = Words(if (settings.language == "system") Locale.getDefault().language else settings.language)
        when (state) {
            is LessonContextState.Active -> {
                val next = state.nextLesson
                val nextName = next?.let { item -> subjects.firstOrNull { it.id == item.subjectId }?.name }
                val breakMinutes = next?.let { (it.startMinute - (state.lesson.startMinute + state.lesson.durationMinutes)).coerceAtLeast(0) }
                val breakDescription = when {
                    breakMinutes == null -> words.t("Last lesson", "Последний урок", "Ultima lecție")
                    breakMinutes == 0 -> words.t("No break before next lesson", "Перемены до следующего урока нет", "Fără pauză până la următoarea lecție")
                    else -> words.t(
                        "Break · ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(next!!.startMinute)} · $breakMinutes min",
                        "Перемена · ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(next!!.startMinute)} · $breakMinutes мин",
                        "Pauză · ${time(state.lesson.startMinute + state.lesson.durationMinutes)}–${time(next!!.startMinute)} · $breakMinutes min"
                    )
                }
                LessonLiveUpdate.update(
                    app, subjects.firstOrNull { it.id == state.lesson.subjectId }?.name.orEmpty(),
                    words.t("Next · ${nextName ?: "No next lesson"}\n$breakDescription", "Далее · ${nextName ?: "уроков нет"}\n$breakDescription", "Urmează · ${nextName ?: "nimic"}\n$breakDescription"),
                    (state.remainingMinutes * 60 - now.second).coerceAtLeast(0), state.progress,
                    words.t("Remaining", "До конца", "Rămân")
                )
            }
            is LessonContextState.Upcoming -> {
                val item = state.lesson
                val subject = subjects.firstOrNull { it.id == item.subjectId }?.name.orEmpty()
                val until = (state.minutesUntilStart * 60 - now.second).coerceAtLeast(0)
                val summary = words.t(
                    "Starts · ${time(item.startMinute)}\nBreak before class",
                    "Начало · ${time(item.startMinute)}\nСейчас перемена",
                    "Începe · ${time(item.startMinute)}\nPauză"
                )
                LessonLiveUpdate.update(app, subject, summary, until, 0f, words.t("Starts in", "До начала", "Începe în"))
            }
            LessonContextState.Empty, LessonContextState.Finished -> LessonLiveUpdate.end(app)
        }
        scheduleNext(app, lessons, closedDays, temporaryOverrides, now)
    }

    private fun time(minute: Int) = "%02d:%02d".format(Locale.ROOT, minute / 60, minute % 60)
}

class LessonScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                LessonBackgroundSchedule.refresh(context)
            } catch (_: Exception) {
                // A future app launch or system time event will reconcile the schedule again.
            } finally {
                pending.finish()
            }
        }
    }
}

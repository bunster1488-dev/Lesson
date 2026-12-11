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
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.ScheduleChangeResolver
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
        now: LocalDateTime = LocalDateTime.now(),
        scheduleChanges: List<ScheduleChangeEntity> = emptyList(),
        schoolClass: String = ""
    ): Long? {
        val boundary = nextBoundaryMillis(lessons, closedDays, now, temporaryOverrides, scheduleChanges, schoolClass)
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
        temporaryOverrides: Map<Long, app.lesson.data.TemporaryBellOverrideEntity> = emptyMap(),
        scheduleChanges: List<ScheduleChangeEntity> = emptyList(),
        schoolClass: String = ""
    ): Long? {
        val boundary = if (scheduleChanges.isEmpty() || schoolClass.isBlank()) {
            LessonTimetable.nextBoundary(lessons, closedDays, now, temporaryOverrides)
        } else {
            val timetable = LessonTimetable.index(lessons)
            val changesByDate = scheduleChanges.groupBy(ScheduleChangeEntity::epochDay)
            (0L..14L).asSequence().flatMap { offset ->
                val date = now.toLocalDate().plusDays(offset)
                val epochDay = date.toEpochDay()
                val day = timetable.lessonsOn(date, epochDay in closedDays, temporaryOverrides[epochDay])
                val effective = ScheduleChangeResolver.effective(day, emptyList(), date, schoolClass, changesByDate[epochDay].orEmpty()).lessons
                effective.asSequence().flatMap { lesson -> sequenceOf(date.atStartOfDay().plusMinutes(lesson.startMinute.toLong()), date.atStartOfDay().plusMinutes((lesson.startMinute + lesson.durationMinutes).toLong())) }
            }.filter { it.isAfter(now) }.minOrNull()
        }
        val today = now.toLocalDate()
        val baseToday = LessonTimetable.lessonsOn(lessons, today, today.toEpochDay() in closedDays, temporaryOverrides[today.toEpochDay()])
        val effectiveToday = ScheduleChangeResolver.effective(baseToday, emptyList(), today, schoolClass, scheduleChanges).lessons
        val state = LessonTimetable.contextState(effectiveToday, now.hour * 60 + now.minute)
        val hasBreakInProgress = state is LessonContextState.Upcoming &&
            effectiveToday.any { it.startMinute + it.durationMinutes <= state.lesson.startMinute }
        val nextProgressTick = if (state is LessonContextState.Active || hasBreakInProgress) {
            now.withSecond(0).withNano(0).plusMinutes((5 - now.minute % 5).toLong())
        } else null
        val next = listOfNotNull(boundary, nextProgressTick).filter { it.isAfter(now) }.minOrNull()
        return next?.let {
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
        val settings = PreferencesStore(app).flow.first()
        closedDays.addAll(settings.awayDays)
        val scheduleChanges = dao.allScheduleChanges()
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val baseDay = LessonTimetable.lessonsOn(lessons, today, today.toEpochDay() in closedDays, temporaryOverrides[today.toEpochDay()])
        val effective = ScheduleChangeResolver.effective(baseDay, subjects, today, settings.schoolClass, scheduleChanges)
        val day = effective.lessons
        fun displaySubject(item: LessonEntity) = effective.replacementSubjectsByLessonId[item.id]
            ?: subjects.firstOrNull { it.id == item.subjectId }
        val state = LessonTimetable.contextState(day, now.hour * 60 + now.minute)
        val words = Words(if (settings.language == "system") Locale.getDefault().language else settings.language)
        when (state) {
            is LessonContextState.Active -> {
                val next = state.nextLesson
                val nextName = next?.let { item -> displaySubject(item)?.name }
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
                    app, displaySubject(state.lesson)?.name.orEmpty(),
                    words.t("Next · ${nextName ?: "No next lesson"}\n$breakDescription", "Далее · ${nextName ?: "уроков нет"}\n$breakDescription", "Urmează · ${nextName ?: "nimic"}\n$breakDescription"),
                    (state.remainingMinutes * 60 - now.second).coerceAtLeast(0),
                    LessonTimetable.progressAt(state.lesson, now.hour * 60 + now.minute, now.second),
                    words.t("Remaining", "До конца", "Rămân")
                )
            }
            is LessonContextState.Upcoming -> {
                val item = state.lesson
                val subject = displaySubject(item)?.name.orEmpty()
                val until = (item.startMinute * 60 - (now.hour * 3600 + now.minute * 60 + now.second)).coerceAtLeast(0)
                val nowMinute = now.hour * 60 + now.minute
                val previous = day.lastOrNull { it.startMinute + it.durationMinutes <= nowMinute }
                val breakTotal = previous?.let { item.startMinute - (it.startMinute + it.durationMinutes) }?.coerceAtLeast(0) ?: 0
                val breakElapsed = if (breakTotal > 0) (breakTotal * 60 - until).coerceIn(0, breakTotal * 60) else 0
                val summary = words.t(
                    "Starts · ${time(item.startMinute)}\nBreak before class",
                    "Начало · ${time(item.startMinute)}\nСейчас перемена",
                    "Începe · ${time(item.startMinute)}\nPauză"
                )
                if (previous != null || until <= 15 * 60) {
                    LessonLiveUpdate.update(app, subject, summary, until, if (breakTotal > 0) breakElapsed.toFloat() / (breakTotal * 60) else 0f, if (breakTotal > 0) words.t("Break", "Перемена", "Pauză") else words.t("Starts in", "До начала", "Începe în"))
                } else LessonLiveUpdate.end(app)
            }
            LessonContextState.Empty, LessonContextState.Finished -> LessonLiveUpdate.end(app)
        }
        val lessonSignature = day.joinToString("|") { item ->
            "${item.id}:${item.subjectId}:${displaySubject(item)?.name.orEmpty()}:${item.startMinute}:${item.durationMinutes}:${item.room}:${item.teacher.orEmpty()}"
        }
        val widgetStateKey = when (state) {
            is LessonContextState.Active -> "${today.toEpochDay()}:active:${state.lesson.id}"
            is LessonContextState.Upcoming -> "${today.toEpochDay()}:upcoming:${state.lesson.id}"
            LessonContextState.Empty, LessonContextState.Finished -> "${today.toEpochDay()}:empty"
        } + ":${settings.schoolClass}:$lessonSignature"
        val widgetPrefs = app.getSharedPreferences("lesson-widget-state", Context.MODE_PRIVATE)
        if (widgetPrefs.getString("state", null) != widgetStateKey) {
            widgetPrefs.edit().putString("state", widgetStateKey).apply()
            LessonWidget.refresh(app)
        }
        scheduleNext(app, lessons, closedDays, temporaryOverrides, now, scheduleChanges, settings.schoolClass)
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

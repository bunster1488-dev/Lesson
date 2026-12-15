package app.lesson.system

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonContextState
import app.lesson.data.LessonEntity
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.ScheduleChangeResolver
import app.lesson.data.TemporaryBellOverrideEntity
import app.lesson.ui.Preferences
import app.lesson.ui.PreferencesStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Applies quiet mode only while a scheduled lesson is active, then restores values it changed. */
object LessonSilence {
    private const val WORK = "lesson-silence-transition"
    private const val STORE = "lesson-silence-state"
    private const val ACTIVE = "active"
    private const val OLD_RING = "old-ring"
    private const val OLD_NOTIFICATION = "old-notification"
    private const val OLD_FILTER = "old-filter"
    private const val CHANGED_FILTER = "changed-filter"

    fun reconcile(context: Context, enabled: Boolean = true) {
        if (enabled) enqueue(context, 1_000L)
        else {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK)
            restore(context)
        }
    }

    fun syncNow(context: Context, activeLesson: Boolean, enabled: Boolean, hasAccess: Boolean) {
        if (enabled && activeLesson && hasAccess) apply(context) else restore(context)
    }

    internal fun nextBoundaryDelayMillis(
        lessons: List<LessonEntity>,
        closed: Set<Long>,
        now: LocalDateTime,
        temporaryOverrides: Map<Long, TemporaryBellOverrideEntity> = emptyMap(),
        scheduleChanges: List<ScheduleChangeEntity> = emptyList(),
        schoolClass: String = "",
    ): Long? {
        if (lessons.isEmpty()) return null
        val zone = ZoneId.systemDefault()
        // Reuse the class-aware boundary, without the notification's five-minute progress ticks.
        val next = LessonBackgroundSchedule.nextBoundaryMillis(
            lessons, closed, now, temporaryOverrides, scheduleChanges, schoolClass,
        ) { false }
        // Work is one-shot. If the next two weeks are closed, re-check before day 15.
        val target = next ?: now.toLocalDate().plusWeeks(2).atStartOfDay(zone).toInstant().toEpochMilli()
        return (target - now.atZone(zone).toInstant().toEpochMilli()).coerceAtLeast(1_000L)
    }

    internal data class Transition(val active: Boolean, val nextDelayMillis: Long?)

    internal fun transition(
        settings: Preferences,
        lessons: List<LessonEntity>,
        closedDays: Set<Long>,
        now: LocalDateTime,
        temporaryOverrides: Map<Long, TemporaryBellOverrideEntity> = emptyMap(),
        changes: List<ScheduleChangeEntity> = emptyList(),
    ): Transition {
        if (!settings.silenceDuringLessons || lessons.isEmpty()) return Transition(false, null)
        val closed = if (settings.awayDays.isEmpty()) closedDays else closedDays + settings.awayDays
        val today = now.toLocalDate()
        val day = today.toEpochDay()
        val base = LessonTimetable.lessonsOn(lessons, today, day in closed, temporaryOverrides[day])
        val effective = ScheduleChangeResolver.effective(base, emptyList(), today, settings.schoolClass, changes)
        val active = LessonTimetable.contextState(effective.lessons, now.hour * 60 + now.minute) is LessonContextState.Active
        val next = nextBoundaryDelayMillis(lessons, closed, now, temporaryOverrides, changes, settings.schoolClass)
        return Transition(active, next)
    }

    internal fun enqueue(context: Context, delayMillis: Long) {
        val request = OneTimeWorkRequestBuilder<LessonSilenceWorker>()
            .setInitialDelay(delayMillis.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
    }

    internal fun apply(context: Context) {
        val notification = context.getSystemService(NotificationManager::class.java)
        if (!notification.isNotificationPolicyAccessGranted) return
        val audio = context.getSystemService(AudioManager::class.java)
        val state = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        if (!state.getBoolean(ACTIVE, false)) {
            val previousFilter = notification.currentInterruptionFilter
            state.edit()
                .putInt(OLD_RING, audio.getStreamVolume(AudioManager.STREAM_RING))
                .putInt(OLD_NOTIFICATION, audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION))
                .putInt(OLD_FILTER, previousFilter)
                .putBoolean(CHANGED_FILTER, previousFilter == NotificationManager.INTERRUPTION_FILTER_ALL || previousFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                .putBoolean(ACTIVE, true)
                .commit()
        } else return
        runCatching { audio.setStreamVolume(AudioManager.STREAM_RING, 0, 0) }
        runCatching { audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0) }
        if (state.getBoolean(CHANGED_FILTER, false)) {
            runCatching { notification.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS) }
        }
    }

    internal fun restore(context: Context) {
        val state = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        if (!state.getBoolean(ACTIVE, false)) return
        val audio = context.getSystemService(AudioManager::class.java)
        val notification = context.getSystemService(NotificationManager::class.java)
        runCatching {
            if (audio.getStreamVolume(AudioManager.STREAM_RING) == 0)
                audio.setStreamVolume(AudioManager.STREAM_RING, state.getInt(OLD_RING, 0), 0)
        }
        runCatching {
            if (audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0)
                audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, state.getInt(OLD_NOTIFICATION, 0), 0)
        }
        if (state.getBoolean(CHANGED_FILTER, false) &&
            notification.isNotificationPolicyAccessGranted &&
            notification.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS
        ) {
            runCatching { notification.setInterruptionFilter(state.getInt(OLD_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)) }
        }
        state.edit().putBoolean(ACTIVE, false).remove(OLD_RING).remove(OLD_NOTIFICATION).remove(OLD_FILTER).remove(CHANGED_FILTER).commit()
    }
}

class LessonSilenceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val settings = PreferencesStore(applicationContext).flow.first()
        if (!settings.silenceDuringLessons) {
            // A previously scheduled request may have started just before the switch changed.
            LessonSilence.restore(applicationContext)
        } else {
            val dao = LessonDatabase.get(applicationContext).dao()
            val lessons = dao.allLessons()
            val closed = dao.allLessonDayClosures().mapTo(mutableSetOf()) { it.epochDay }
            val temporaryOverrides = dao.allTemporaryBellOverrides().associateBy { it.epochDay }
            val changes = if (settings.schoolClass.isNotBlank()) dao.allScheduleChanges() else emptyList()
            val plan = LessonSilence.transition(settings, lessons, closed, LocalDateTime.now(), temporaryOverrides, changes)
            if (!isStopped) {
                val access = applicationContext.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
                LessonSilence.syncNow(applicationContext, plan.active, settings.silenceDuringLessons, access)
                plan.nextDelayMillis?.let { LessonSilence.enqueue(applicationContext, it) }
            }
        }
        Result.success()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Result.retry()
    }
}

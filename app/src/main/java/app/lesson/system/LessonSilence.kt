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
import app.lesson.data.LessonTimetable
import app.lesson.ui.PreferencesStore
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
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

    fun reconcile(context: Context) = enqueue(context, 1_000L)

    fun syncNow(context: Context, activeLesson: Boolean, enabled: Boolean, hasAccess: Boolean) {
        if (enabled && activeLesson && hasAccess) apply(context) else restore(context)
    }

    internal fun nextBoundaryDelayMillis(
        lessons: List<app.lesson.data.LessonEntity>,
        closed: Set<Long>,
        now: LocalDateTime,
        temporaryOverrides: Map<Long, app.lesson.data.TemporaryBellOverrideEntity> = emptyMap()
    ): Long? {
        val next = LessonTimetable.nextBoundary(lessons, closed, now, temporaryOverrides)
        return next?.let { Duration.between(now, it).toMillis().coerceAtLeast(1_000L) }
    }

    private fun enqueue(context: Context, delayMillis: Long) {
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

    internal fun enqueueNext(context: Context, lessons: List<app.lesson.data.LessonEntity>, closed: Set<Long>, now: LocalDateTime, temporaryOverrides: Map<Long, app.lesson.data.TemporaryBellOverrideEntity> = emptyMap()) {
        nextBoundaryDelayMillis(lessons, closed, now, temporaryOverrides)?.let { enqueue(context, it) }
    }
}

class LessonSilenceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val settings = PreferencesStore(applicationContext).flow.first()
        val enabled = settings.silenceDuringLessons
        val dao = LessonDatabase.get(applicationContext).dao()
        val lessons = dao.allLessons()
        val closed = dao.allLessonDayClosures().mapTo(mutableSetOf()) { it.epochDay }.apply { addAll(settings.awayDays) }
        val temporaryOverrides = dao.allTemporaryBellOverrides().associateBy { it.epochDay }
        val now = LocalDateTime.now()
        val dayLessons = LessonTimetable.lessonsOn(lessons, now.toLocalDate(), now.toLocalDate().toEpochDay() in closed, temporaryOverrides[now.toLocalDate().toEpochDay()])
        val active = LessonTimetable.contextState(dayLessons, now.hour * 60 + now.minute) is LessonContextState.Active
        val access = applicationContext.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        if (enabled && active && access) LessonSilence.apply(applicationContext)
        else LessonSilence.restore(applicationContext)
        LessonSilence.enqueueNext(applicationContext, lessons, closed, now, temporaryOverrides)
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}

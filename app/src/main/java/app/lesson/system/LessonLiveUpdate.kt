package app.lesson.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.RequiresApi
import app.lesson.MainActivity
import app.lesson.R
import app.lesson.ai.SmartIntervalKind
import app.lesson.ai.SmartTimingStatus
import app.lesson.ai.SmartTodayState
import app.lesson.ui.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal fun liveUpdateProgressUnits(progress: Float): Int = (progress.coerceIn(0f, 1f) * 1_000).roundToInt()

private const val LEGACY_SMART_TODAY_ID = 4108
internal fun isLegacySmartToday(id: Int, tag: String?, channelId: String?): Boolean =
    id == LEGACY_SMART_TODAY_ID && tag == null && channelId == LessonLiveUpdate.SMART_TODAY_CHANNEL

internal fun Notification.Builder.buildLiveUpdate(requested: Boolean): Notification {
    val standard = build()
    if (!requested || Build.VERSION.SDK_INT < 36 || standard.hasPromotableCharacteristics()) return standard

    // Early Android 16 builds required colorization. Keep the standard style on platforms that accept it.
    val legacy = setColorized(true).build()
    return if (legacy.hasPromotableCharacteristics()) legacy else setColorized(false).build()
}

/** Android Live Update for the user's active, time-sensitive school lesson. */
object LessonLiveUpdate {
    private const val CHANNEL = "lesson-live-class"
    private const val ID = 4107
    internal const val SMART_TODAY_CHANNEL = "lesson-smart-today"
    internal const val SMART_TODAY_ID = 4111
    @Volatile private var legacyIdChecked = false
    private const val OPEN_SMART_TODAY = "app.lesson.action.OPEN_SMART_TODAY"
    private const val REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private val smartTodayUri = Uri.parse("lesson://smart-today/session")

    internal fun canShowLessonProgress(context: Context): Boolean {
        if (!SchoolReminders.notificationsAllowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        // The channel is created lazily on first delivery. A missing channel is not a block.
        return manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun update(
        context: Context,
        subject: String,
        summary: String,
        secondsRemaining: Int,
        progress: Float,
        remainingLabel: String = "Remaining"
    ) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        val notification = buildNotification(app, subject, summary, secondsRemaining, progress, remainingLabel)
        runCatching { manager.notify(ID, notification) }
    }

    internal fun buildNotification(
        context: Context,
        subject: String,
        summary: String,
        secondsRemaining: Int,
        progress: Float,
        remainingLabel: String = "Remaining"
    ): Notification {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= 26) {
            app.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Active lesson", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Time remaining in the current lesson" }
            )
        }
        val seconds = secondsRemaining.coerceAtLeast(0)
        val countdown = "%02d:%02d".format(seconds / 60, seconds % 60)
        // Keep the compact notification line short enough to survive OEM truncation.
        val details = summary.lineSequence().map(String::trim).filter(String::isNotBlank).take(2).joinToString(" · ").take(56)
        val open = PendingIntent.getActivity(
            app, ID, Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val extras = Bundle().apply { putBoolean(REQUEST_PROMOTED_ONGOING, true) }
        val builder = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(subject)
            .setContentText(if (Build.VERSION.SDK_INT >= 36) details else "$countdown · $remainingLabel")
            .apply { if (Build.VERSION.SDK_INT < 36) setSubText(details.take(42)) }
            .setWhen(System.currentTimeMillis() + seconds * 1_000L)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(seconds * 1_000L + 30_000L)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(true)
            .setOnlyAlertOnce(true)
            .addExtras(extras)
            .apply {
                if (Build.VERSION.SDK_INT >= 36) {
                    setLiveProgress(app, progress)
                } else {
                    setContentText("$countdown · $remainingLabel")
                    setStyle(Notification.BigTextStyle().bigText("$countdown · $remainingLabel\n$details"))
                    setProgress(100, (progress.coerceIn(0f, 1f) * 100).toInt(), false)
                }
            }
        return builder.buildLiveUpdate(requested = true)
    }

    fun end(context: Context) {
        runCatching { context.applicationContext.getSystemService(NotificationManager::class.java).cancel(ID) }
    }

    internal fun opensSmartToday(intent: Intent?): Boolean =
        intent != null && intent.action == OPEN_SMART_TODAY && intent.data == smartTodayUri

    // Old versions used the untagged homework ID for both channels. Serialize the
    // check and cancellation with homework delivery so a new reminder cannot be lost.
    internal fun clearLegacySmartToday(manager: NotificationManager) {
        synchronized(SchoolReminders) {
            val legacy = manager.activeNotifications.any { isLegacySmartToday(it.id, it.tag, it.notification.channelId) }
            if (legacy) manager.cancel(LEGACY_SMART_TODAY_ID)
        }
    }

    internal suspend fun observeSmartToday(context: Context, states: Flow<SmartTodayState>, words: Words) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        if (!legacyIdChecked) withContext(Dispatchers.IO) {
            legacyIdChecked = runCatching { clearLegacySmartToday(manager) }.isSuccess
        }
        states
            // Wait for the first restored run or for the initial plan data to finish loading.
            .filter { it.run != null || it.ready }
            .map { SmartTodayLiveSession.from(it) }
            .distinctUntilChanged()
            .collectLatest { session ->
                if (session == null) {
                    manager.cancel(SMART_TODAY_ID)
                    return@collectLatest
                }
                if (!manager.areNotificationsEnabled()) return@collectLatest
                val remainingMillis = session.remainingMillis(SystemClock.elapsedRealtime())
                runCatching {
                    manager.notify(SMART_TODAY_ID, buildSmartTodayNotification(app, session, words, remainingMillis))
                }
                if (session.status == SmartTimingStatus.ACTIVE && remainingMillis > 0) {
                    // SystemUI ticks the chronometer. Only repost when its countdown reaches zero.
                    delay(remainingMillis)
                    runCatching {
                        manager.notify(SMART_TODAY_ID, buildSmartTodayNotification(app, session, words, remainingMillis = 0))
                    }
                }
            }
    }

    internal fun buildSmartTodayNotification(
        context: Context,
        session: SmartTodayLiveSession,
        words: Words,
        remainingMillis: Long,
        wallTimeMillis: Long = System.currentTimeMillis(),
    ): Notification {
        val title = words.t("Smart Today", "Умный план на сегодня", "Plan inteligent pentru azi")
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(SMART_TODAY_CHANNEL, title, NotificationManager.IMPORTANCE_LOW).apply {
                description = words.t("Current study session", "Текущая учебная сессия", "Sesiunea de studiu curentă")
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
        )
        val open = PendingIntent.getActivity(
            context,
            SMART_TODAY_ID,
            Intent(context, MainActivity::class.java)
                .setAction(OPEN_SMART_TODAY)
                .setData(smartTodayUri)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val publicVersion = Notification.Builder(context, SMART_TODAY_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(title)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        val countdown = session.status == SmartTimingStatus.ACTIVE && remainingMillis > 0
        val status = when (session.status) {
            SmartTimingStatus.ACTIVE -> if (countdown) words.t("Studying", "Занятие", "Studiu")
                else words.t("Planned time reached", "Время по плану вышло", "Timpul planificat a expirat")
            SmartTimingStatus.PAUSED -> {
                val seconds = (remainingMillis + 999L) / 1_000L
                val time = String.format(words.locale, "%02d:%02d", seconds / 60, seconds % 60)
                words.t("Paused · $time left", "Пауза · осталось $time", "Pauză · mai sunt $time")
            }
            SmartTimingStatus.INTERRUPTED -> words.t("Timer interrupted", "Отсчёт прерван", "Cronometru întrerupt")
            SmartTimingStatus.COMPLETED -> ""
        }
        val step = "${session.position + 1}/${session.stepCount}"
        val progress = session.position.toFloat() / session.stepCount
        return Notification.Builder(context, SMART_TODAY_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(session.subject ?: title)
            .setContentText(session.task)
            .setSubText(words.t("Step $step · $status", "Шаг $step · $status", "Pasul $step · $status"))
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(countdown)
            .setShowWhen(countdown)
            .apply {
                if (countdown) {
                    // Translate the monotonic remainder to the wall base required by Notification.when.
                    setWhen(wallTimeMillis + remainingMillis)
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                    setTimeoutAfter(remainingMillis + 5_000L)
                }
                if (Build.VERSION.SDK_INT >= 36) {
                    if (countdown) {
                        addExtras(Bundle().apply { putBoolean(REQUEST_PROMOTED_ONGOING, true) })
                    }
                    setLiveProgress(context, progress)
                } else {
                    setProgress(1_000, liveUpdateProgressUnits(progress), false)
                }
            }
            .buildLiveUpdate(requested = countdown)
    }

    @RequiresApi(36)
    private fun Notification.Builder.setLiveProgress(context: Context, progress: Float) {
        val accent = Color.rgb(211, 255, 101)
        setStyle(
            Notification.ProgressStyle()
                .setProgress(liveUpdateProgressUnits(progress))
                .setStyledByProgress(true)
                .addProgressSegment(Notification.ProgressStyle.Segment(1_000).setColor(accent))
                .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_stat_lesson)),
        )
    }
}

internal data class SmartTodayLiveSession(
    val subject: String?,
    val task: String,
    val position: Int,
    val stepCount: Int,
    val status: SmartTimingStatus,
    val activeSinceElapsedMillis: Long?,
    val loggedActiveMillis: Long,
    val plannedMillis: Long,
) {
    fun remainingMillis(nowElapsedMillis: Long): Long {
        val activeMillis = activeSinceElapsedMillis?.let { (nowElapsedMillis - it).coerceAtLeast(0) } ?: 0L
        return (plannedMillis - loggedActiveMillis - activeMillis).coerceAtLeast(0)
    }

    companion object {
        fun from(state: SmartTodayState): SmartTodayLiveSession? {
            val run = state.run?.takeUnless { it.finished } ?: return null
            val step = run.plan.steps.getOrNull(run.position) ?: return null
            val candidate = state.catalog.firstOrNull { it.id == step.targetId }
            val subjectId = step.subjectId ?: candidate?.subjectId
            val subject = (step.subjectName ?: state.subjects.firstOrNull { it.id == subjectId }?.name)?.trim()?.take(80)
            val liveInterval = run.timing?.open?.takeIf { it.kind == SmartIntervalKind.ACTIVE }
            return SmartTodayLiveSession(
                subject = subject?.takeIf(String::isNotEmpty),
                task = step.title.orEmpty().ifBlank { candidate?.title.orEmpty() }.ifBlank { step.goal }.trim().take(120),
                position = run.position,
                stepCount = run.plan.steps.size,
                status = run.timingStatus,
                activeSinceElapsedMillis = liveInterval?.started?.elapsedRealtimeMillis,
                loggedActiveMillis = run.timing?.activeMillis(run.position) ?: 0L,
                plannedMillis = step.plannedMinutes * 60_000L,
            )
        }
    }
}

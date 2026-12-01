package app.lesson.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import app.lesson.MainActivity
import app.lesson.R

/** Android Live Update for the user's active, time-sensitive school lesson. */
object LessonLiveUpdate {
    private const val CHANNEL = "lesson-live-class"
    private const val ID = 4107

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
        val extras = Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }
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
            .setOnlyAlertOnce(true)
            .addExtras(extras)
            .apply {
                if (Build.VERSION.SDK_INT >= 36) {
                    val accent = Color.rgb(211, 255, 101)
                    val style = Notification.ProgressStyle()
                        .setProgress((progress.coerceIn(0f, 1f) * 1_000).toInt())
                        .setStyledByProgress(true)
                        .addProgressSegment(Notification.ProgressStyle.Segment(1_000).setColor(accent))
                        .addProgressPoint(Notification.ProgressStyle.Point(1_000).setColor(accent))
                    setStyle(style)
                } else {
                    setContentText("$countdown · $remainingLabel")
                    setStyle(Notification.BigTextStyle().bigText("$countdown · $remainingLabel\n$details"))
                    setProgress(100, (progress.coerceIn(0f, 1f) * 100).toInt(), false)
                }
            }
        var notification = builder.build()
        // Android 16 devices without the newer rich-ongoing flag still require colorization
        // for promotion. Newer system builds accept the uncolorized ProgressStyle path above.
        if (Build.VERSION.SDK_INT == 36 && !notification.hasPromotableCharacteristics()) {
            builder.setColorized(true)
            notification = builder.build()
        }
        return notification
    }

    fun end(context: Context) {
        runCatching { context.applicationContext.getSystemService(NotificationManager::class.java).cancel(ID) }
    }
}

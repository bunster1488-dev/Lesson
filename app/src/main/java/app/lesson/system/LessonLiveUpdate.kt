package app.lesson.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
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
        progress: Float
    ) {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Active lesson", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Time remaining in the current lesson" }
            )
        }
        val body = summary
        val open = PendingIntent.getActivity(
            app, ID, Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val publicVersion = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_lesson)
            .setContentTitle("Lesson in progress")
            .setContentText("Your current class is in progress")
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
        val extras = Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_lesson)
            .setContentTitle(subject)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setWhen(System.currentTimeMillis() + secondsRemaining.coerceAtLeast(0) * 1_000L)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(secondsRemaining.coerceAtLeast(0) * 1_000L + 30_000L)
            .setProgress(100, (progress.coerceIn(0f, 1f) * 100).toInt(), false)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addExtras(extras)
            .build()
        runCatching { manager.notify(ID, notification) }
    }

    fun end(context: Context) {
        runCatching { context.applicationContext.getSystemService(NotificationManager::class.java).cancel(ID) }
    }
}

package app.lesson.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import app.lesson.ui.Words

/** A one-time affordance requested on the band. Android owns the data switch. */
internal object WearInternetHelp {
    private const val CHANNEL = "lesswear-internet-request"
    private const val NOTIFICATION = 9040

    fun show(context: Context, language: String = context.resources.configuration.locales[0].language): Boolean {
        val app = context.applicationContext
        val manager = app.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        val words = Words(language)
        val title = words.t("Internet settings", "Настройки интернета", "Setări de internet")
        val description = words.t(
            "Tap to open Android internet settings.", "Нажмите, чтобы открыть настройки интернета Android.",
            "Atinge pentru a deschide setările de internet Android.",
        )
        return runCatching {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "LessWear", NotificationManager.IMPORTANCE_LOW))
            if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
            val panel = if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                else Settings.ACTION_WIRELESS_SETTINGS
            val action = Intent(panel).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).let { target ->
                if (target.resolveActivity(app.packageManager) != null) target
                else Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val open = PendingIntent.getActivity(app, NOTIFICATION, action,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(NOTIFICATION, NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(title)
                .setContentText(description)
                .setContentIntent(open)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setTimeoutAfter(120_000L)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build())
            true
        }.getOrDefault(false)
    }
}

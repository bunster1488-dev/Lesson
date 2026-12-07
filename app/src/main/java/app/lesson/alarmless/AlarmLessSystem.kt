package app.lesson.alarmless

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.lesson.R
import app.lesson.ui.PreferencesStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal enum class AlarmAccess { READY, EXACT, NOTIFICATIONS }

internal class AlarmLessSystem(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    fun access(): AlarmAccess = when {
        Build.VERSION.SDK_INT >= 31 && !manager.canScheduleExactAlarms() -> AlarmAccess.EXACT
        !NotificationManagerCompat.from(context).areNotificationsEnabled() -> AlarmAccess.NOTIFICATIONS
        else -> AlarmAccess.READY
    }

    fun settings(permission: AlarmAccess, mode: String? = null): Intent = when {
        permission == AlarmAccess.EXACT && Build.VERSION.SDK_INT >= 31 ->
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
        mode != null -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel(mode))
        else -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    }

    fun canUseFullScreen(): Boolean = if (Build.VERSION.SDK_INT >= 34) {
        notifications.canUseFullScreenIntent()
    } else true

    fun fullScreenSettings(): Intent = Intent(
        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"),
    )

    fun channelDisabled(mode: String): Boolean =
        notifications.getNotificationChannel(channel(mode))?.importance == NotificationManager.IMPORTANCE_NONE

    fun schedule(alarm: AlarmLessEntity, occurrence: AlarmOccurrenceEntity): Boolean {
        if (access() != AlarmAccess.READY || channelDisabled(alarm.mode)) return false
        val deliver = action(FIRE, occurrence)
        return try {
            if (alarm.mode == AlarmMode.REMINDER.name) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, occurrence.scheduledAt, deliver)
            } else {
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(occurrence.scheduledAt, open(occurrence)), deliver)
            }
            true
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Android rejected the alarm schedule", exception)
            deliver.cancel()
            false
        }
    }

    fun cancel(occurrence: AlarmOccurrenceEntity) {
        val existing = PendingIntent.getBroadcast(
            context, 0, receiverIntent(FIRE, occurrence), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            manager.cancel(existing)
            existing.cancel()
        }
    }

    fun open(occurrence: AlarmOccurrenceEntity): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, AlarmRingingActivity::class.java)
            .setData(uri("open", occurrence)).putExtra(EXTRA_OCCURRENCE, occurrence.id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    suspend fun refreshLanguage() {
        AlarmWords.language = PreferencesStore(context).flow.first().language
    }

    fun ensureChannels() {
        val words = AlarmWords.device(context)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL_RING, words.ringChannel, NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        notifications.createNotificationChannel(NotificationChannel(CHANNEL_REMINDER, words.reminderChannel, NotificationManager.IMPORTANCE_DEFAULT).apply {
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
    }

    fun notification(alarm: AlarmLessEntity, occurrence: AlarmOccurrenceEntity, initiateFullScreen: Boolean = false): Notification {
        ensureChannels()
        val words = AlarmWords.device(context)
        val reminder = alarm.mode == AlarmMode.REMINDER.name
        val text = if (reminder) occurrence.reminderText else if (alarm.mode == AlarmMode.CARDS.name) words.cards else words.ringing
        val public = NotificationCompat.Builder(context, channel(alarm.mode))
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(if (reminder) words.reminder else words.ringing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        return NotificationCompat.Builder(context, channel(alarm.mode))
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle(alarm.title.ifBlank { words.alarm })
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(if (reminder) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(open(occurrence))
            .setDeleteIntent(action(DISMISS, occurrence))
            .setOnlyAlertOnce(true)
            .setOngoing(!reminder)
            .setAutoCancel(false)
            .addAction(0, words.snooze, action(SNOOZE, occurrence))
            .addAction(0, words.stop, action(DISMISS, occurrence))
            .apply {
                if (initiateFullScreen && alarm.usesFullScreen() && canUseFullScreen() &&
                    (notifications.getNotificationChannel(CHANNEL_RING)?.importance ?: 0) >= NotificationManager.IMPORTANCE_HIGH
                ) setFullScreenIntent(open(occurrence), true)
            }
            .build()
    }

    fun show(alarm: AlarmLessEntity, occurrence: AlarmOccurrenceEntity, initiateFullScreen: Boolean = false): Boolean {
        if (access() != AlarmAccess.READY || channelDisabled(alarm.mode)) return false
        return runCatching {
            notifications.notify(occurrence.id, OCCURRENCE_NOTIFICATION, notification(alarm, occurrence, initiateFullScreen))
        }.onFailure { Log.w(TAG, "Android did not display the alarm notification", it) }.isSuccess
    }

    fun hide(occurrenceId: String) = notifications.cancel(occurrenceId, OCCURRENCE_NOTIFICATION)

    private fun channel(mode: String): String = if (mode == AlarmMode.REMINDER.name) CHANNEL_REMINDER else CHANNEL_RING

    private fun action(action: String, occurrence: AlarmOccurrenceEntity): PendingIntent = PendingIntent.getBroadcast(
        context, 0, receiverIntent(action, occurrence), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun receiverIntent(action: String, occurrence: AlarmOccurrenceEntity) = Intent(context, AlarmLessReceiver::class.java)
        .setAction(action).setData(uri(action, occurrence))
        .putExtra(EXTRA_OCCURRENCE, occurrence.id).putExtra(EXTRA_ALARM, occurrence.alarmId)

    private fun uri(action: String, occurrence: AlarmOccurrenceEntity): Uri = Uri.Builder()
        .scheme("lesson-alarmless").authority(context.packageName).appendPath(action)
        .appendPath(occurrence.alarmId).appendPath(occurrence.id).build()

    companion object {
        const val TAG = "AlarmLess"
        const val FIRE = "app.lesson.alarmless.FIRE"
        const val SNOOZE = "app.lesson.alarmless.SNOOZE"
        const val DISMISS = "app.lesson.alarmless.DISMISS"
        const val EXTRA_OCCURRENCE = "alarmOccurrenceId"
        const val EXTRA_ALARM = "alarmId"
        private const val CHANNEL_RING = "alarmless_ringing"
        private const val CHANNEL_REMINDER = "alarmless_reminders"
        private const val OCCURRENCE_NOTIFICATION = 7100
    }
}

class AlarmLessReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = AlarmLessStore.get(context)
                val alarmId = intent.getStringExtra(AlarmLessSystem.EXTRA_ALARM)
                val occurrenceId = intent.getStringExtra(AlarmLessSystem.EXTRA_OCCURRENCE)
                when (intent.action) {
                    AlarmLessSystem.FIRE -> if (alarmId != null && occurrenceId != null) store.fire(alarmId, occurrenceId)
                    AlarmLessSystem.DISMISS -> if (alarmId != null && occurrenceId != null) {
                        AlarmPlaybackService.stop(occurrenceId)
                        AlarmLessSystem(context).hide(occurrenceId)
                        store.dismiss(alarmId, occurrenceId)
                    }
                    AlarmLessSystem.SNOOZE -> if (alarmId != null && occurrenceId != null) store.snooze(alarmId, occurrenceId)
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> store.reconcile()
                    Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> store.reconcile(clockChanged = true)
                }
            } catch (exception: Exception) {
                Log.w(AlarmLessSystem.TAG, "Could not handle alarm event", exception)
            } finally {
                pending.finish()
            }
        }
    }
}


internal fun AlarmLessEntity.usesFullScreen(): Boolean = fullScreen &&
    (mode == AlarmMode.NORMAL.name || mode == AlarmMode.CARDS.name)

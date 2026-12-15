package app.lesson.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.*
import app.lesson.MainActivity
import app.lesson.R
import app.lesson.data.LessonDatabase
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One opt-in periodic task; timing is intentionally inexact and controlled by Android. */
object SchoolReminders {
    private const val WORK_NAME = "lesson-daily-homework"
    internal const val SNOOZE_WORK = "lesson-homework-snooze"
    internal const val SNOOZE_ACTION = "app.lesson.action.SNOOZE_HOMEWORK"
    internal const val INPUT_SNOOZED = "homework-snoozed"
    internal const val CHANNEL = "lesson-homework"
    internal const val NOTIFICATION = 4108
    @Synchronized
    internal fun postNotification(manager: NotificationManager, notification: Notification) {
        manager.notify(NOTIFICATION, notification)
    }

    internal fun preferences(context:Context) = context.applicationContext.getSharedPreferences("school-automation",Context.MODE_PRIVATE)
    fun enabled(context:Context)=preferences(context).getBoolean("reminders",false)
    fun notificationsAllowed(context:Context):Boolean =
        (Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()

    fun setEnabled(context:Context,enabled:Boolean) {
        preferences(context).edit().putBoolean("reminders",enabled).apply()
        val manager=WorkManager.getInstance(context)
        if(enabled) {
            val now=ZonedDateTime.now()
            var next=now.withHour(18).withMinute(0).withSecond(0).withNano(0)
            if(!next.isAfter(now))next=next.plusDays(1)
            val work=PeriodicWorkRequestBuilder<HomeworkReminderWorker>(24,TimeUnit.HOURS)
                .setInitialDelay(Duration.between(now,next))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.MINUTES)
                .build()
            manager.enqueueUniquePeriodicWork(WORK_NAME,ExistingPeriodicWorkPolicy.UPDATE,work)
        } else {
            manager.cancelUniqueWork(WORK_NAME)
            manager.cancelUniqueWork(SNOOZE_WORK)
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION)
        }
    }
}

class HomeworkSnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SchoolReminders.SNOOZE_ACTION || !SchoolReminders.enabled(context)) return
        val work = OneTimeWorkRequestBuilder<HomeworkReminderWorker>()
            .setInitialDelay(30, TimeUnit.MINUTES)
            .setInputData(workDataOf(SchoolReminders.INPUT_SNOOZED to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SchoolReminders.SNOOZE_WORK, ExistingWorkPolicy.REPLACE, work)
        context.getSystemService(NotificationManager::class.java)?.cancel(SchoolReminders.NOTIFICATION)
    }
}

class HomeworkReminderWorker(context:Context,parameters:WorkerParameters):CoroutineWorker(context,parameters) {
    override suspend fun doWork():Result {
        if(!SchoolReminders.enabled(applicationContext)||!SchoolReminders.notificationsAllowed(applicationContext))return Result.success()
        return try {
            val today=LocalDate.now().toEpochDay()
            val settings=SchoolReminders.preferences(applicationContext)
            if(!inputData.getBoolean(SchoolReminders.INPUT_SNOOZED, false) && settings.getLong("last-notified-day",Long.MIN_VALUE)==today)return Result.success()
            val dao=LessonDatabase.get(applicationContext).dao()
            val count=dao.dueHomeworkCount(today+1)
            val exams=dao.upcomingExamCount(today,today+7)
            if(count==0 && exams==0){(applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(SchoolReminders.NOTIFICATION);return Result.success()}
            val prefs=PreferencesStore(applicationContext).flow.first()
            val w=Words(if(prefs.language=="system")Locale.getDefault().language else prefs.language)
            val manager=applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(SchoolReminders.CHANNEL,w.t("Homework reminders","Напоминания о заданиях","Mementouri pentru teme"),NotificationManager.IMPORTANCE_DEFAULT))
            val intent=PendingIntent.getActivity(applicationContext,SchoolReminders.NOTIFICATION,Intent(applicationContext,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val public=Notification.Builder(applicationContext,SchoolReminders.CHANNEL).setSmallIcon(R.drawable.ic_reminder).setContentTitle("Lesson").setContentText(w.t("A school reminder","Учебное напоминание","Un memento școlar")).build()
            val body=when {
                exams>0 && count>0 -> w.t("$count unfinished tasks due by tomorrow · $exams upcoming tests this week.","Невыполненных заданий к завтрашнему дню: $count · контрольных на этой неделе: $exams.","$count teme nefinalizate până mâine · $exams teste în această săptămână.")
                exams>0 -> w.t("Prepare for $exams upcoming tests this week.","На этой неделе контрольных: $exams. Пора начать подготовку.","Pregătește-te pentru $exams teste din această săptămână.")
                else -> w.t("$count unfinished assignments due by tomorrow.","Невыполненных заданий к завтрашнему дню: $count.","$count teme nefinalizate cu termen până mâine.")
            }
            val title=if(exams>0)w.t("Tests coming up","Скоро контрольные","Urmează teste") else w.t("A clearer tomorrow","План на завтра","Un plan pentru mâine")
            val snooze = PendingIntent.getBroadcast(applicationContext, 4109,
                Intent(applicationContext, HomeworkSnoozeReceiver::class.java).setAction(SchoolReminders.SNOOZE_ACTION),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification=Notification.Builder(applicationContext,SchoolReminders.CHANNEL).setSmallIcon(R.drawable.ic_reminder).setContentTitle(title)
                .setContentText(body).setStyle(Notification.BigTextStyle().bigText(body)).setContentIntent(intent).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public).setOnlyAlertOnce(true)
                .addAction(Notification.Action.Builder(null,
                    w.t("Remind in 30 min", "Напомнить через 30 мин", "Amintește în 30 min"), snooze).build())
                .build()
            if(SchoolReminders.enabled(applicationContext)&&SchoolReminders.notificationsAllowed(applicationContext)) {
                SchoolReminders.postNotification(manager, notification)
                settings.edit().putLong("last-notified-day",today).apply()
            }
            Result.success()
        } catch(cancelled:kotlinx.coroutines.CancellationException){throw cancelled}
        catch(_:Exception){if(runAttemptCount<3)Result.retry() else Result.failure()}
    }
}

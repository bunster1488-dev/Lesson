package app.lesson.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import app.lesson.R
import app.lesson.ai.SmartPlan
import app.lesson.ai.SmartRun
import app.lesson.ai.SmartStep
import app.lesson.ai.SmartTodayState
import app.lesson.ui.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonNotificationIsolationTest {
    @get:Rule val permission: TestRule = if (Build.VERSION.SDK_INT >= 33) {
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    } else TestRule { base, _ -> base }

    @Test fun legacyCleanupAndPlanChangesDoNotDismissHomework() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        val homeworkId = SchoolReminders.NOTIFICATION
        val planId = LessonLiveUpdate.SMART_TODAY_ID
        assertNotEquals(homeworkId, planId)
        fun channels() = manager.activeNotifications
            .filter { it.tag == null && (it.id == homeworkId || it.id == planId) }
            .associate { it.id to it.notification.channelId }
        assumeTrue("Run with no pre-existing homework or plan notification", channels().isEmpty())
        suspend fun expect(vararg values: Pair<Int, String>) {
            val expected = mapOf(*values)
            withTimeoutOrNull(5_000L) { while (channels() != expected) delay(50L) }
            assertEquals(expected, channels())
        }

        val words = Words("en")
        val plan = SmartPlan("Study", listOf(SmartStep("a", 1, "Read")), false, 1, "test")
        val studying = SmartTodayState(run = SmartRun(plan, expiresAt = 60_000L, startedAt = 0L))
        val idle = SmartTodayState(ready = true)
        val homework = homeworkId to SchoolReminders.CHANNEL
        val smart = planId to LessonLiveUpdate.SMART_TODAY_CHANNEL
        manager.createNotificationChannel(NotificationChannel(
            SchoolReminders.CHANNEL, "Homework reminders", NotificationManager.IMPORTANCE_DEFAULT,
        ))
        val reminder = Notification.Builder(context, SchoolReminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder).setContentTitle("Homework").build()
        val legacy = LessonLiveUpdate.buildSmartTodayNotification(
            context, requireNotNull(SmartTodayLiveSession.from(studying)), words, 60_000L,
        )
        try {
            manager.notify(4108, legacy)
            expect(4108 to LessonLiveUpdate.SMART_TODAY_CHANNEL)
            LessonLiveUpdate.clearLegacySmartToday(manager)
            expect()

            SchoolReminders.postNotification(manager, reminder)
            expect(homework)
            LessonLiveUpdate.clearLegacySmartToday(manager)
            LessonLiveUpdate.observeSmartToday(context, flowOf(idle), words)
            LessonLiveUpdate.observeSmartToday(context, flowOf(studying), words)
            expect(homework, smart)
            LessonLiveUpdate.observeSmartToday(context, flowOf(idle), words)
            expect(homework)
            LessonLiveUpdate.observeSmartToday(context, flowOf(studying), words)
            expect(homework, smart)
            manager.cancel(homeworkId)
            expect(smart)
        } finally {
            manager.cancel(homeworkId)
            manager.cancel(planId)
        }
    }
}

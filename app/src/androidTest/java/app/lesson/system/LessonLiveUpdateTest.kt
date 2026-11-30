package app.lesson.system

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonLiveUpdateTest {
    @Test fun postsOngoingLessonUpdateVisibleOnLockScreenWithCountdown() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        LessonLiveUpdate.update(
            context = context,
            subject = "Mathematics",
            summary = "18 min left · Biology · Break 09:45–09:55 · 10 min",
            secondsRemaining = 1_080,
            progress = .6f
        )
        var notification = manager.activeNotifications.firstOrNull { it.id == 4107 }?.notification
        val notificationDeadline = System.currentTimeMillis() + 2_000
        while (notification == null && System.currentTimeMillis() < notificationDeadline) {
            Thread.sleep(50)
            notification = manager.activeNotifications.firstOrNull { it.id == 4107 }?.notification
        }
        assertNotNull("Ongoing lesson Live Update should be posted", notification)
        assertTrue(notification!!.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(R.drawable.ic_stat_lesson, notification.smallIcon?.resId)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        assertEquals(android.app.Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertNull(notification.publicVersion)
        assertEquals("Mathematics", notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE))
        assertTrue(notification.extras.getBoolean(android.app.Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(android.app.Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        LessonLiveUpdate.end(context)
    }
}

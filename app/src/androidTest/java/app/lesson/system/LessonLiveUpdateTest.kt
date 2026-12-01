package app.lesson.system

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonLiveUpdateTest {
    @Test fun activeLessonNotificationIsPublicOngoingAndPromotableOnApi36() {
        if (Build.VERSION.SDK_INT < 36) return
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = LessonLiveUpdate.buildNotification(context, "Mathematics", "Now · Biology next", 1_245, .42f, "Remaining")
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals("Now · Biology next", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertNotEquals(0, notification.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals("Mathematics", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        assertFalse("Colorized notifications cannot qualify for a Live Update", notification.extras.getBoolean(Notification.EXTRA_COLORIZED, false))
        assertTrue("API 36 should recognize the notification as promotable; notification=$notification, channel=${manager.getNotificationChannel("lesson-live-class")?.importance}", notification.hasPromotableCharacteristics())
    }
}

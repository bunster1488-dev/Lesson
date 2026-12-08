package app.lesson.system

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ai.SmartTimingStatus
import app.lesson.R
import app.lesson.ui.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
        val acceptsStandardStyle = Notification.Builder(context, "lesson-live-class")
            .setSmallIcon(R.drawable.ic_stat_lesson)
            .setContentTitle("Lesson")
            .setStyle(Notification.ProgressStyle())
            .setOngoing(true)
            .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            .build()
            .hasPromotableCharacteristics()
        if (acceptsStandardStyle) assertFalse(notification.extras.getBoolean(Notification.EXTRA_COLORIZED, false))
        assertTrue("API 36 should recognize the notification as promotable; notification=$notification, channel=${manager.getNotificationChannel("lesson-live-class")?.importance}", notification.hasPromotableCharacteristics())
    }

    @Test fun smartTodayUsesSeparatePrivateSurfaceAndNativeActiveTimer() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val session = SmartTodayLiveSession(
            subject = "Private subject",
            task = "Private assignment",
            position = 1,
            stepCount = 2,
            status = SmartTimingStatus.ACTIVE,
            activeSinceElapsedMillis = 900_000L,
            loggedActiveMillis = 15_000L,
            plannedMillis = 120_000L,
        )
        val words = Words("en")
        val remaining = session.remainingMillis(945_000L)
        val active = LessonLiveUpdate.buildSmartTodayNotification(context, session, words, remaining, 5_000_000L)
        assertEquals(LessonLiveUpdate.SMART_TODAY_CHANNEL, active.channelId)
        assertEquals(Notification.VISIBILITY_PRIVATE, active.visibility)
        assertEquals("Private subject", active.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Private assignment", active.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(5_060_000L, active.`when`)
        assertTrue(active.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        val publicVersion = requireNotNull(active.publicVersion)
        assertEquals("Smart Today", publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertNull(publicVersion.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertFalse(publicVersion.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        if (Build.VERSION.SDK_INT >= 36) {
            assertTrue(active.hasPromotableCharacteristics())
        } else {
            assertEquals(500, active.extras.getInt(Notification.EXTRA_PROGRESS))
        }

        val pausedSession = session.copy(
            status = SmartTimingStatus.PAUSED,
            activeSinceElapsedMillis = null,
            loggedActiveMillis = 60_000L,
        )
        val paused = LessonLiveUpdate.buildSmartTodayNotification(context, pausedSession, words, remaining)
        assertEquals("Step 2/2 · Paused · 01:00 left", paused.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString())
        assertFalse(paused.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(0, paused.flags and Notification.FLAG_ONGOING_EVENT)
    }
}

package app.lesson.lessupdate

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.lesson.MainActivity
import app.lesson.alarmless.AlarmChangeStatus
import app.lesson.alarmless.AlarmLessEntity
import app.lesson.alarmless.AlarmLessStore
import app.lesson.alarmless.AlarmOccurrenceEntity
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.lesscards.LessCardsRating
import app.lesson.lesscards.LessCardsSchedule
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessUpdateDeliveryTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = if (Build.VERSION.SDK_INT >= 33) {
        RuleChain.outerRule(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)).around(compose)
    } else RuleChain.outerRule(compose)

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val database get() = LessonDatabase.get(context)
    private val updates get() = LessUpdateStore.get(context)

    @Test fun alarmAndReminderAreDeliveredByAndroidAndTheirActionsReachTheCorrectOccurrence() {
        val manager = context.getSystemService(AlarmManager::class.java)
        assertTrue("Grant exact alarm special access on the test device",
            Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())
        val target = ZonedDateTime.now().plusSeconds(12).plusMinutes(1).truncatedTo(ChronoUnit.MINUTES)
        val token = System.currentTimeMillis()
        val alarm = AlarmLessEntity(title = "Alarm $token", dateEpochDay = target.toLocalDate().toEpochDay(),
            minuteOfDay = target.hour * 60 + target.minute, daysMask = 0, vibrate = false, volumePercent = 10)
        val reminder = StudyReminder(title = "Reminder $token", details = "Study before tomorrow",
            date = target.toLocalDate(), time = target.toLocalTime())
        val alarms = AlarmLessStore.get(context)
        val alarmDao = database.alarmLessDao()
        try {
            val occurrence = runBlocking {
                assertEquals(AlarmChangeStatus.SCHEDULED, alarms.save(alarm).status)
                assertEquals(target.toInstant().toEpochMilli(), updates.save(reminder).scheduledFor)
                requireNotNull(alarmDao.regularOccurrence(alarm.id))
            }
            assertEquals(target.toInstant().toEpochMilli(), occurrence.scheduledAt)
            compose.waitUntil(100_000) {
                ((notificationFor(alarm.title)?.flags ?: 0) and Notification.FLAG_FOREGROUND_SERVICE) != 0 &&
                    notificationFor(reminder.title) != null
            }
            val ringing = requireNotNull(notificationFor(alarm.title))
            val notice = requireNotNull(notificationFor(reminder.title))
            assertEquals(reminder.details, notice.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            assertEquals(AlarmOccurrenceEntity.ACTIVE, runBlocking { alarmDao.occurrence(occurrence.id)?.state })
            assertEquals(occurrence.scheduledAt, updates.reminders.value.single { it.id == reminder.id }.delivered)
            val stop = ringing.actions[1].actionIntent
            val snooze = notice.actions[1].actionIntent
            stop.send()
            snooze.send()
            compose.waitUntil(10_000) {
                notificationFor(alarm.title) == null && notificationFor(reminder.title) == null &&
                    updates.reminders.value.any { it.id == reminder.id && it.snoozedUntil > it.delivered }
            }
            assertEquals(AlarmOccurrenceEntity.DISMISSED, runBlocking { alarmDao.occurrence(occurrence.id)?.state })
            val snoozed = updates.reminders.value.single { it.id == reminder.id }
            assertFalse(snoozed.isActionable)
            assertTrue(snoozed.isScheduled)
            assertEquals(snoozed.snoozedUntil, snoozed.scheduledFor)
            runBlocking {
                assertTrue(updates.snooze(reminder.id, snoozed.delivered))
                assertFalse(updates.complete(reminder.id, snoozed.delivered))
                assertEquals(snoozed.snoozedUntil, updates.reminders.value.single { it.id == reminder.id }.snoozedUntil)
                assertNotNull(scheduledReminder(snoozed))
                updates.cancelSnooze(snoozed)
                val cancelled = updates.reminders.value.single { it.id == reminder.id }
                assertFalse(cancelled.isScheduled)
                assertEquals(0L, cancelled.scheduledFor)
                assertEquals(0L, cancelled.snoozedUntil)
                assertNull(scheduledReminder(snoozed))
            }
        } finally {
            runBlocking {
                alarms.alarm(alarm.id)?.let { alarms.delete(it.id, it.revision) }
                updates.delete(reminder.id)
            }
        }
    }

    @Test fun rotationNotificationOpensOnlyItsCardAndRecordsOneFsrsResult() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val host = compose.activity
        lateinit var launchIntent: Intent
        compose.activityRule.scenario.onActivity { launchIntent = Intent(it.intent) }
        val cards = database.lessCardsDao()
        val today = LocalDate.now().toEpochDay()
        val token = System.currentTimeMillis()
        val (deck, unrelatedDeck) = runBlocking {
            cards.upsertDeck(LessCardsDeckEntity(name = "Pinned deck $token")) to
                cards.upsertDeck(LessCardsDeckEntity(name = "Unrelated deck $token"))
        }
        val front = "Target card $token"
        val distractor = "First due card $token"
        val answer = "Answer to target $token"
        try {
            val (first, target, unrelated) = runBlocking {
                Triple(
                    cards.upsertCard(LessCardsCardEntity(deckId = deck, front = distractor, back = "First", dueEpochDay = today - 1)),
                    cards.upsertCard(LessCardsCardEntity(deckId = deck, front = front, back = answer, dueEpochDay = today)),
                    cards.upsertCard(LessCardsCardEntity(deckId = unrelatedDeck, front = "Other", back = "Unrelated", dueEpochDay = today - 2)),
                ).also { updates.start(deck, interval = 5, duration = 20, questionFirst = false) }
            }
            val initial = waitForNotification(distractor)
            initial.actions[1].actionIntent.send()
            val posted = waitForNotification(front)
            assertEquals(answer, posted.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            assertNotNull(posted.contentIntent)
            if (Build.VERSION.SDK_INT >= 36) assertTrue(posted.hasPromotableCharacteristics())
            val original = runBlocking { requireNotNull(cards.cardForContext(target)) }
            assertEquals(0L, original.reviewCount)
            sendActivityPendingIntent(requireNotNull(posted.contentIntent))
            compose.waitUntil(10_000) { compose.onAllNodesWithText(front).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(front).assertIsDisplayed()
            compose.onNodeWithText(distractor).assertDoesNotExist()
            compose.onNodeWithText("Show answer").performClick()
            compose.onNodeWithText(answer).assertIsDisplayed()
            compose.onNodeWithText("Good").performClick()
            val expected = LessCardsSchedule.review(original, today, LessCardsRating.GOOD)
            compose.waitUntil(10_000) { runBlocking { cards.cardForContext(target)?.reviewCount == 1L } }
            val reviewed = runBlocking { requireNotNull(cards.cardForContext(target)) }
            assertEquals(expected.nextDay(today, LessCardsRating.GOOD), reviewed.dueEpochDay)
            assertEquals(expected.stability, reviewed.stability, 0.0)
            runBlocking {
                assertEquals(0L, cards.cardForContext(first)?.reviewCount)
                assertEquals(0L, cards.cardForContext(unrelated)?.reviewCount)
            }
            posted.actions[2].actionIntent.send()
            compose.waitUntil(10_000) { updates.rotation.value == null && notificationFor(front) == null }
        } finally {
            try {
                runBlocking {
                    updates.rotation.value?.takeIf { it.deckId == deck }?.let { updates.control(LessUpdateStore.STOP, it.started) }
                    cards.deleteDeck(deck)
                    cards.deleteDeck(unrelatedDeck)
                }
            } finally {
                // The real notification sets a new intent. Restore only the harness's launch
                // intent after the assertions so ActivityScenario can observe host teardown.
                instrumentation.runOnMainSync {
                    if (!host.isDestroyed) host.setIntent(launchIntent)
                }
            }
        }
    }

    private fun notificationFor(title: String): Notification? = notifications.activeNotifications.firstOrNull {
        it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() == title
    }?.notification

    private fun scheduledReminder(reminder: StudyReminder): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, LessUpdateReceiver::class.java).setAction(LessUpdateStore.REMINDER)
            .setData(Uri.fromParts("lesson-reminder", "${reminder.id}/${reminder.scheduledFor}", null)),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun waitForNotification(title: String): Notification {
        compose.waitUntil(10_000) { notificationFor(title) != null }
        return requireNotNull(notificationFor(title))
    }

    private fun sendActivityPendingIntent(pending: PendingIntent) {
        compose.activityRule.scenario.onActivity { pending.send() }
    }
}

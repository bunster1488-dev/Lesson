package app.lesson.alarmless

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import app.lesson.data.LessonDatabase
import app.lesson.system.WearConnection
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearAlarmEditStoreTest {
    private lateinit var context: Context
    private lateinit var db: LessonDatabase
    private lateinit var store: AlarmLessStore
    private lateinit var alarm: AlarmLessEntity
    private lateinit var pending: AlarmOccurrenceEntity
    private val dao get() = db.alarmLessDao()
    private val manager get() = context.getSystemService(AlarmManager::class.java)
    private fun armedTimes() = shadowOf(manager).scheduledAlarms.mapNotNull { it.alarmClockInfo?.triggerTime }
    private val sharing get() = context.getSharedPreferences("lesson-wear-export", Context.MODE_PRIVATE)
    private val requestId = "1796490481524-ab123456cd234567"
    private val target get() = LocalDate.ofEpochDay(checkNotNull(alarm.dateEpochDay)).plusDays(1).atTime(8, 35)

    @Before fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).allowMainThreadQueries().build()
        store = AlarmLessStore(context, db)
        sharing.edit().putBoolean("scheduled-items", true).commit()
        val result = store.save(AlarmLessEntity(
            title = "Будильник".repeat(12), reminder = "Keep this text ".repeat(30), daysMask = 0,
            dateEpochDay = LocalDate.now().plusDays(2).toEpochDay(), minuteOfDay = 440,
            sound = "CUSTOM", soundUri = "content://lesson/clock", vibrate = false,
            volumePercent = 31, snoozeMinutes = 9, fullScreen = true,
        ))
        assertEquals(AlarmChangeStatus.SCHEDULED, result.status)
        alarm = checkNotNull(result.alarm)
        pending = checkNotNull(dao.regularOccurrence(alarm.id))
    }

    @After fun close() {
        sharing.edit().remove("scheduled-items").commit()
        db.close()
    }

    private suspend fun edit(
        receiver: AlarmLessStore = store, id: String = requestId, time: LocalDateTime = target,
        occurrence: String = pending.id, revision: Long = alarm.revision,
    ) = receiver.rescheduleFromWear(alarm.id, revision, occurrence, id, time) { WearConnection.scheduledEnabled(context) }

    private suspend fun assertOriginalStillArmed() {
        assertEquals(alarm, dao.alarm(alarm.id))
        assertEquals(listOf(pending), dao.openOccurrences(alarm.id))
        assertEquals(listOf(pending.scheduledAt), armedTimes())
        assertEquals(pending.scheduledAt, manager.nextAlarmClock?.triggerTime)
    }

    @Test fun lostAckSurvivesStoreRecreationAndNeverResurrectsACancelledAlarm() = runBlocking {
        assertEquals(WearAlarmEditResult.OK, edit())
        val updated = alarm.copy(revision = alarm.revision + 1,
            dateEpochDay = target.toLocalDate().toEpochDay(), minuteOfDay = 8 * 60 + 35)
        val replacement = dao.openOccurrences(alarm.id).single()
        assertEquals(updated, dao.alarm(alarm.id))
        assertNotEquals(pending.id, replacement.id)
        assertEquals(updated.revision, replacement.alarmRevision)
        assertEquals(target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), replacement.scheduledAt)
        assertEquals(replacement.scheduledAt, manager.nextAlarmClock?.triggerTime)
        assertNull(dao.occurrence(pending.id))

        val reopened = AlarmLessStore(context, db)
        assertEquals(WearAlarmEditResult.OK, edit(receiver = reopened))
        assertEquals(WearAlarmEditResult.CONFLICT, edit(receiver = reopened, id = "1796490481524-ab123456cd234568"))
        assertEquals(WearAlarmEditResult.CONFLICT, edit(receiver = reopened, time = target.plusMinutes(1)))
        assertEquals(updated, dao.alarm(alarm.id))
        assertEquals(listOf(replacement), dao.openOccurrences(alarm.id))
        assertEquals(listOf(replacement.scheduledAt), armedTimes())
        assertTrue(reopened.delete(alarm.id, updated.revision))
        assertEquals(WearAlarmEditResult.CONFLICT, edit(receiver = reopened))
        assertNull(manager.nextAlarmClock)
        assertNull(dao.alarm(alarm.id))
    }

    @Test fun staleOccurrenceAndPhoneSideEditAreConflictsEvenWhenTimesMatch() = runBlocking {
        assertEquals(WearAlarmEditResult.CONFLICT, edit(occurrence = UUID.randomUUID().toString()))
        assertEquals(WearAlarmEditResult.CONFLICT, edit(revision = 0))
        assertOriginalStillArmed()
        val phone = store.save(alarm.copy(
            title = "Updated on phone", dateEpochDay = target.toLocalDate().toEpochDay(), minuteOfDay = 8 * 60 + 35,
        ), alarm.revision)
        val current = dao.regularOccurrence(alarm.id)
        assertEquals(WearAlarmEditResult.CONFLICT, edit())
        assertEquals(phone.alarm, dao.alarm(alarm.id))
        assertEquals(current, dao.regularOccurrence(alarm.id))
    }

    @Test fun ringingSnoozedDisabledAndNonStandardAlarmsAreNotEditable() = runBlocking {
        val active = pending.copy(state = AlarmOccurrenceEntity.ACTIVE, firedAt = System.currentTimeMillis())
        dao.saveOccurrence(active)
        assertEquals(WearAlarmEditResult.CONFLICT, edit())
        assertEquals(active, dao.occurrence(pending.id))
        dao.saveOccurrence(pending.copy(snoozed = true))
        assertEquals(WearAlarmEditResult.CONFLICT, edit())
        dao.saveOccurrence(pending)
        for (other in listOf(alarm.copy(enabled = false), alarm.copy(daysMask = AlarmTime.DAILY, dateEpochDay = null),
            alarm.copy(mode = "CARDS"), alarm.copy(mode = "REMINDER"))) {
            dao.saveAlarm(other)
            assertNull(store.wearEditOccurrence(other))
            assertEquals(WearAlarmEditResult.CONFLICT, edit())
            assertEquals(other, dao.alarm(alarm.id))
            assertEquals(pending, dao.regularOccurrence(alarm.id))
        }
    }

    @Test fun revokedSharingBlockedNotificationsAndExpiredTimesKeepOldDelivery() = runBlocking {
        sharing.edit().putBoolean("scheduled-items", false).commit()
        assertEquals(WearAlarmEditResult.SHARING_OFF, edit())
        sharing.edit().putBoolean("scheduled-items", true).commit()
        assertEquals(WearAlarmEditResult.INVALID, edit(time = LocalDate.now().minusDays(1).atTime(8, 0)))
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        notifications.setNotificationsEnabled(false)
        try {
            assertFalse(store.canDeliverStandardAlarm())
            assertEquals(WearAlarmEditResult.ACCESS_REQUIRED, edit())
            assertOriginalStillArmed()
        } finally {
            notifications.setNotificationsEnabled(true)
        }
    }

    @Test fun failureAfterArmingReplacementRollsBackBothRowsAndKeepsOnlyOldOsAlarm() = runBlocking {
        // This DELETE is the final write, after setAlarmClock and before the Room commit.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_wear_edit BEFORE DELETE ON alarmless_occurrences " +
                "BEGIN SELECT RAISE(ABORT, 'injected failure'); END",
        )
        assertTrue(runCatching { edit() }.isFailure)
        assertOriginalStillArmed()
    }

    @Test fun ambiguousAndMissingLocalTimesDoNotSilentlyMoveTheAlarm() = runBlocking {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val refreshed = store.save(alarm, alarm.revision)
            alarm = checkNotNull(refreshed.alarm)
            pending = checkNotNull(dao.regularOccurrence(alarm.id))
            val year = LocalDate.now().year + 1
            val gap = LocalDate.of(year, 3, 1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.SUNDAY))
            val overlap = LocalDate.of(year, 11, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.SUNDAY))
            assertEquals(WearAlarmEditResult.INVALID, edit(time = gap.atTime(2, 30)))
            assertEquals(WearAlarmEditResult.INVALID, edit(time = overlap.atTime(1, 30)))
            assertOriginalStillArmed()
        } finally {
            TimeZone.setDefault(previous)
        }
    }
}

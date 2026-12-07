package app.lesson.alarmless

import app.lesson.data.BackupData
import app.lesson.data.SubjectEntity
import app.lesson.lesscards.LessCardsDeckEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AlarmLessBackupTest {
    private val school = BackupData(
        subjects = listOf(SubjectEntity(1, "English")), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
        lessCardsDecks = listOf(LessCardsDeckEntity(2, "Verbs")),
    )

    @Test fun definitionsKeepPortableSettingsAndResetDeviceSpecificRingtone() {
        val alarm = AlarmLessEntity(revision = 3, title = "Verbs", mode = "CARDS", deckId = 2, subjectId = 1,
            sound = "CUSTOM", soundUri = "content://media/external/audio/media/27", fullScreen = true)
        val link = AlarmDeckSubjectEntity(2, 1)
        val encoded = AlarmLessBackup.encode(AlarmLessBackup.Snapshot(listOf(alarm), listOf(link)), school)
        assertFalse(encoded.toString().contains("content://"))
        val decoded = AlarmLessBackup.decode(encoded, school)
        assertEquals(listOf(link), decoded.links)
        assertEquals(alarm.copy(revision = 0, sound = "SYSTEM", soundUri = null), decoded.alarms.single())
    }

    @Test fun rejectsCoercionAndReferencesThatDoNotExistInRestoredSchoolData() {
        val alarm = AlarmLessEntity(title = "Verbs", deckId = 2)
        val encoded = AlarmLessBackup.encode(AlarmLessBackup.Snapshot(listOf(alarm), emptyList()), school)
        val item = encoded.getJSONArray("alarms").getJSONObject(0)
        item.put("deckId", 3)
        assertThrows(IllegalArgumentException::class.java) { AlarmLessBackup.decode(encoded, school) }
        item.put("deckId", "2")
        assertThrows(IllegalArgumentException::class.java) { AlarmLessBackup.decode(encoded, school) }
    }
}

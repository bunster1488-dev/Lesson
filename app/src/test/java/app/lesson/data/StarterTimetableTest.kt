package app.lesson.data

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class StarterTimetableTest {
    private lateinit var db: LessonDatabase
    private val dao get() = db.dao()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LessonDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun close() = db.close()

    @Test fun seedsSevenCorrectlyTimedLessonsForEachSchoolDayOnlyOnce() = runBlocking {
        assertTrue(StarterTimetable.seedIfEmpty(db))
        val subjects = dao.allSubjects().associateBy { it.id }
        val lessons = dao.allLessons()
        assertEquals(35, lessons.size)
        assertEquals((1..5).toList(), lessons.map { it.dayOfWeek }.distinct().sorted())
        assertEquals(listOf(510, 565, 620, 675, 735, 800, 855), lessons.filter { it.dayOfWeek == 1 }.map { it.startMinute }.sorted())
        assertEquals("Химия", subjects.getValue(lessons.first { it.dayOfWeek == 1 && it.startMinute == 510 }.subjectId).name)
        assertEquals("Русский", subjects.getValue(lessons.first { it.dayOfWeek == 3 && it.startMinute == 565 }.subjectId).name)
        assertFalse(StarterTimetable.seedIfEmpty(db))
        assertEquals(35, dao.allLessons().size)
    }
}

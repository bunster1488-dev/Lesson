package app.lesson.data

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class EmptyTimetableTest {
    private lateinit var database: LessonDatabase

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(), LessonDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After fun close() = database.close()

    @Test fun newDatabaseContainsNoLessonsOrSubjects() = runBlocking {
        assertTrue(database.dao().allLessons().isEmpty())
        assertTrue(database.dao().allSubjects().isEmpty())
    }
}

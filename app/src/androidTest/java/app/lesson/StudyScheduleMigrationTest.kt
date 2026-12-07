package app.lesson

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import app.lesson.data.StudyScheduleHistoryEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudyScheduleMigrationTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), LessonDatabase::class.java,
    )

    @Test fun upgradePreservesLessonsAndStartsWithEmptyScheduleHistory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        helper.createDatabase(DATABASE, 12).use { previous ->
            previous.execSQL("INSERT INTO subjects(id, name, color) VALUES (1, 'Matematică', 0)")
            previous.execSQL(
                "INSERT INTO lessons(id, subjectId, dayOfWeek, startMinute, durationMinutes, room, recurrence, teacher) " +
                    "VALUES (2, 1, 3, 480, 45, 'R25', 'WEEKLY', 'Ionescu')",
            )
        }

        val database = Room.databaseBuilder(context, LessonDatabase::class.java, DATABASE).build()
        try {
            val dao = database.dao()
            val lesson = dao.allLessons().single()
            assertEquals(2L, lesson.id)
            assertEquals(45, lesson.durationMinutes)
            assertEquals("R25", lesson.room)
            assertEquals("Ionescu", lesson.teacher)
            assertNull(dao.latestStudyScheduleDay())

            val snapshot = StudyScheduleHistoryEntity(20_000L, """{"lessons":[],"cancelled":[],"extras":[]}""")
            dao.saveStudySchedule(snapshot)
            assertEquals(snapshot, dao.studyScheduleForDay(snapshot.epochDay))
        } finally {
            database.close()
            context.deleteDatabase(DATABASE)
        }
    }

    private companion object { const val DATABASE = "lesson-study-schedule-migration-test.db" }
}

package app.lesson

import androidx.room.Room
import app.lesson.data.LessonContextState
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonDayClosureEntity
import app.lesson.data.LessonEntity
import app.lesson.data.LessonRepository
import app.lesson.data.LessonTimetable
import app.lesson.data.ScheduleChangeEntity
import app.lesson.data.ScheduleChangeResolver
import app.lesson.data.SubjectEntity
import app.lesson.data.TemporaryBellOverrideEntity
import app.lesson.diary.DiaryDraft
import app.lesson.diary.DiaryLayout
import app.lesson.diary.matchDiarySubject
import app.lesson.system.LessonBackgroundSchedule
import app.lesson.system.launcherLessonSummary
import app.lesson.ui.AssignmentList
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercise the consumers of imported rows, not just the backup codec or the OCR parser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SchoolDataFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    private val monday = LocalDate.of(2026, 12, 7)
    private lateinit var school: LessonDatabase
    private val dao get() = school.dao()

    private fun openSchool() = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(), LessonDatabase::class.java,
    ).allowMainThreadQueries().build()

    @Before fun open() { school = openSchool() }
    @After fun close() { school.close() }

    private suspend fun timetableBackup(): String {
        val source = openSchool()
        try {
            val from = source.dao()
            val day = monday.toEpochDay()
            from.upsertSubject(SubjectEntity(1, "Математика"))
            from.upsertLesson(LessonEntity(1, 1, 1, 480))
            from.upsertLesson(LessonEntity(2, 1, 1, 540))
            from.upsertLesson(LessonEntity(3, 1, 1, 600))
            from.upsertLesson(LessonEntity(4, 1, 2, 480))
            from.upsertLesson(LessonEntity(5, 1, 3, 495))
            from.closeLessonDay(LessonDayClosureEntity(day + 1))
            from.upsertTemporaryBellOverrides(listOf(TemporaryBellOverrideEntity(day, 30, 5)))
            from.upsertScheduleChanges(listOf(
                ScheduleChangeEntity(epochDay = day, className = "7A", lessonNumber = 1, kind = "CANCELLED"),
                ScheduleChangeEntity(epochDay = day, className = "7A", lessonNumber = 2,
                    kind = "REPLACEMENT", replacementSubject = "Биология", room = "207"),
                ScheduleChangeEntity(epochDay = day, className = "7B", lessonNumber = 3, kind = "CANCELLED"),
            ))
            return LessonRepository(source).exportJson()
        } finally {
            source.close()
        }
    }

    private suspend fun nextWake(now: LocalDateTime) = LessonBackgroundSchedule.nextBoundaryMillis(
        dao.allLessons(), dao.allLessonDayClosures().mapTo(mutableSetOf()) { it.epochDay }, now,
        dao.allTemporaryBellOverrides().associateBy { it.epochDay }, dao.allScheduleChanges(), "7A",
        progressAllowed = { false },
    )

    private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun restoredBellsAndChangesAgreeAcrossTimerLauncherAndBackgroundBoundary() = runBlocking {
        LessonRepository(school, temporary.root).importJson(timetableBackup())
        val base = LessonTimetable.lessonsOn(dao.allLessons(), monday,
            dao.isLessonDayClosed(monday.toEpochDay()), dao.allTemporaryBellOverrides().single())
        val effective = ScheduleChangeResolver.effective(base, dao.allSubjects(), monday, "7A", dao.allScheduleChanges())
        val lessons = effective.lessons
        // Slot 1 is cancelled, not renumbered. Slot 2 is now 08:35–09:05, slot 3 still exists for 7A.
        val active = LessonTimetable.contextState(lessons, 8 * 60 + 54) as LessonContextState.Active
        assertEquals("Биология", effective.replacementSubjectsByLessonId[active.lesson.id]?.name)
        assertEquals("207", active.lesson.room)
        assertEquals(11, active.remainingMinutes)
        val summary = launcherLessonSummary(lessons, active)
        assertEquals(1, summary.position)
        assertEquals(1, summary.remaining)
        assertEquals(3L, summary.following.single().id)
        assertEquals(monday.atTime(9, 5).millis(), nextWake(monday.atTime(8, 54)))
        val breakTime = LessonTimetable.contextState(lessons, 9 * 60 + 5) as LessonContextState.Upcoming
        assertEquals(5, breakTime.minutesUntilStart)
        assertEquals(2, launcherLessonSummary(lessons, breakTime).position)
        assertEquals(monday.atTime(9, 10).millis(), nextWake(monday.atTime(9, 5)))
    }

    @Test fun undoingImportReopensTuesdayForTheVeryNextBackgroundAlarm() = runBlocking {
        dao.upsertSubject(SubjectEntity(7, "Физика"))
        dao.upsertLesson(LessonEntity(7, 7, 2, 510))
        val repository = LessonRepository(school, temporary.root)
        val afterMonday = monday.atTime(9, 40)
        repository.importJson(timetableBackup())
        assertEquals(monday.plusDays(2).atTime(8, 15).millis(), nextWake(afterMonday))
        repository.restorePrevious()
        assertEquals(monday.plusDays(1).atTime(8, 30).millis(), nextWake(afterMonday))
    }

    private suspend fun scannedDraft(): DiaryDraft {
        val known = dao.allSubjects().map { it.name }
        val rows = DiaryLayout.delimitedRows("""
            Понедельник 2026-12-07
            № | Предмет | ДЗ | Оценка
            1 | Био. | Страница 35 | 9
        """.trimIndent()).map { it.copy(subject = matchDiarySubject(it.subject, known)) }
        return DiaryDraft.fromRows(rows, hasSchedule = true, gradeScale = 10, knownSubjectNames = known.toSet())
    }

    @Test fun onlyReviewedHomeworkReachesTodayAndRetryDoesNotReopenIt() = runBlocking {
        dao.upsertSubject(SubjectEntity(7, "Биология"))
        val draft = scannedDraft()
        assertEquals(1, draft.grades.size)
        val due = monday.plusDays(1).toEpochDay()
        // Review corrects the page and due date and excludes grades. Creating the plan must not save it.
        val corrected = draft.homework.single().copy(homework = "Страница 36", date = "2026-12-08")
        val plan = draft.copy(homework = listOf(corrected), grades = emptyList()).toPlan()
        assertTrue(dao.allHomework().isEmpty())
        assertEquals(1, plan.write(school).added)
        val task = dao.allHomework().single()
        assertEquals(7L, task.subjectId)
        assertEquals("Страница 36", task.text)
        assertTrue(dao.allGrades().isEmpty())
        assertFalse(AssignmentList.TODAY.includes(task, due - 1))
        assertTrue(AssignmentList.TODAY.includes(task, due))
        assertEquals(0, dao.dueHomeworkCount(due - 1))
        assertEquals(1, dao.dueHomeworkCount(due))
        dao.setHomeworkCompleted(task.id, true)
        val repeated = plan.write(school)
        assertEquals(0, repeated.added)
        assertEquals(1, repeated.duplicates)
        assertEquals(task.copy(completed = true), dao.allHomework().single())
        assertEquals(0, dao.dueHomeworkCount(due))
    }

    @Test fun deletingSubjectWhileReviewIsOpenDoesNotRecreateItOnConfirmation() = runBlocking {
        val biology = SubjectEntity(7, "Биология")
        dao.upsertSubject(biology)
        val draft = scannedDraft()
        dao.deleteSubject(biology)
        val result = draft.toPlan().write(school)
        assertEquals(0, result.added)
        assertEquals(2, result.omitted)
        assertTrue(dao.allSubjects().isEmpty())
        assertTrue(dao.allHomework().isEmpty())
        assertTrue(dao.allGrades().isEmpty())
    }
}

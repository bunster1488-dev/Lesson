package app.lesson.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class StudyTimeTest {
    private val monday = LocalDate.of(2026, 12, 7)

    @Test fun periodsRespectIsoWeeksAndYearBoundaries() {
        assertEquals(monday..monday.plusDays(6), StudyPeriod.WEEK.dates(monday.plusDays(3)))
        assertEquals(LocalDate.of(2026, 9, 1)..LocalDate.of(2027, 8, 31),
            StudyPeriod.SCHOOL_YEAR.dates(LocalDate.of(2027, 1, 2)))
        assertEquals(LocalDate.of(2026, 10, 1)..LocalDate.of(2026, 12, 31), StudyPeriod.QUARTER.dates(monday))
    }

    @Test fun absenceAlternatingWeeksAndCancelledSlotsUseEffectiveTimetable() {
        val first = LessonEntity(1, 7, 1, 480, 45)
        val middle = LessonEntity(2, 7, 1, 535, 45)
        val last = LessonEntity(3, 8, 1, 590, 40, recurrence = LessonTimetable.alternatingWeek(monday))
        val cancelled = ScheduleChangeEntity(epochDay = monday.toEpochDay(), className = "7A",
            lessonNumber = 2, kind = "CANCELLED")
        val timetable = EffectiveStudySchedule(
            listOf(first, middle, last), listOf(SubjectEntity(7, "Math"), SubjectEntity(8, "History")),
            setOf(monday.plusDays(14).toEpochDay()), emptyMap(), listOf(cancelled), "7A", emptyList(),
        )
        val day = StudyTime.day(timetable.on(monday), monday.atTime(9, 0))
        assertEquals(150, day.schoolMinutes)
        assertEquals(85, day.lessonMinutes)
        assertEquals(45, day.windowMinutes)
        assertEquals(20, day.breakMinutes)
        assertEquals(2, day.breakCount)
        assertEquals(60, day.elapsedMinutes)
        assertEquals(90, day.remainingMinutes)
        assertEquals(2, day.lessonCount)
        assertEquals(2, timetable.on(monday.plusDays(7)).lessons.size)
        assertEquals(emptyList<StudySchoolLesson>(), timetable.on(monday.plusDays(14)).lessons)
    }

    @Test fun overlappingLessonsAndExtracurricularTimeDoNotInflateTotals() {
        val day = StudySchoolDay(monday, listOf(
            StudySchoolLesson(StudyMinutes(480, 540), 1, "Math"),
            StudySchoolLesson(StudyMinutes(510, 570), 2, "History"),
        ), extras = listOf(StudyMinutes(560, 590), StudyMinutes(580, 600)))
        val time = StudyTime.day(day, monday.atTime(12, 0))
        assertEquals(90, time.schoolMinutes)
        assertEquals(90, time.lessonMinutes)
        assertEquals(30, time.extraMinutes)
        assertEquals(listOf(30, 30), time.subjects.map(SubjectStudyTime::minutes))
    }

    @Test fun historicalHolesAreUnknownAndCapturedDaysSurviveChangedTimetable() {
        val now = monday.plusDays(2).atTime(12, 0)
        val captured = StudySchoolDay(monday, listOf(
            StudySchoolLesson(StudyMinutes(480, 520), 7, "Old subject")
        ))
        val edited = EffectiveStudySchedule(
            listOf(LessonEntity(1, 8, 1, 600, 90)), listOf(SubjectEntity(8, "New subject")),
            emptySet(), emptyMap(), emptyList(), "", emptyList(),
        )
        val summary = StudyTime.period(monday..monday.plusDays(2), now, listOf(captured), edited)
        assertEquals(40, summary.schoolMinutes)
        assertEquals(1, summary.historicalDaysMissing)
        assertEquals(listOf("Old subject"), summary.subjects.map(SubjectStudyTime::label))
        assertNull(summary.averageWeek)
    }

    @Test fun backupAcceptsOldFilesAndValidatesHistoricalIntervals() {
        val day = StudySchoolDay(monday, listOf(StudySchoolLesson(StudyMinutes(540, 585), 7, "Math")))
        val entity = StudyScheduleHistory.capture(day)
        val backup = JSONObject().put("format", "lesson-backup").put("version", 1)
        listOf("subjects", "lessons", "homework", "grades", "notes", "books").forEach { backup.put(it, JSONArray()) }
        assertEquals(emptyList<StudyScheduleHistoryEntity>(), LessonRepository.parseBackup(backup.toString()).studyScheduleHistory)
        val data = JSONObject(entity.schedule)
        val record = JSONObject().put("date", entity.epochDay).put("schedule", data)
        backup.put("studyScheduleHistory", JSONArray().put(record))
        val restored = LessonRepository.parseBackup(backup.toString()).studyScheduleHistory.single()
        assertEquals(day, StudyScheduleHistory.read(restored))
        data.getJSONArray("lessons").getJSONObject(0).put("end", 180)
        assertThrows(IllegalArgumentException::class.java) { LessonRepository.parseBackup(backup.toString()) }
    }
}

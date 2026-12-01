package app.lesson.data

import androidx.room.withTransaction

/** User-provided weekly timetable; seeds only when there are no lesson rows yet. */
internal object StarterTimetable {
    private val bellTimes = listOf(510, 565, 620, 675, 735, 800, 855)
    private val subjectsByWeekday = listOf(
        listOf("Химия", "Математика", "История", "Информатика", "Румынский", "Немецкий", "Биология"),
        listOf("Математика", "Физра", "Русский", "Английский", "Немецкий", "Физика", "Музыка"),
        listOf("Русский", "Русский", "Труд", "Румынский", "География", "Гражданское воспитание", "ИКТРН"),
        listOf("Немецкий", "Румынский", "Английский", "Биология", "Развитие личности", "Математика", "Физра"),
        listOf("Русский", "Русский", "Математика", "История", "Физика", "ИЗО", "Румынский")
    )

    suspend fun seedIfEmpty(database: LessonDatabase): Boolean {
        val dao = database.dao()
        return database.withTransaction {
            if (dao.allLessons().isNotEmpty()) return@withTransaction false
            val subjectIds = dao.allSubjects().associate { it.name.trim().lowercase() to it.id }.toMutableMap()
            subjectsByWeekday.forEachIndexed { dayIndex, dailySubjects ->
                dailySubjects.forEachIndexed { lessonIndex, subjectName ->
                    val key = subjectName.lowercase()
                    val subjectId = subjectIds[key] ?: dao.upsertSubject(SubjectEntity(name = subjectName)).also {
                        subjectIds[key] = it
                    }
                    dao.upsertLesson(LessonEntity(
                        subjectId = subjectId,
                        dayOfWeek = dayIndex + 1,
                        startMinute = bellTimes[lessonIndex],
                        durationMinutes = 45
                    ))
                }
            }
            true
        }
    }
}

package app.lesson.diary

import app.lesson.data.*
import org.json.JSONObject
import androidx.room.withTransaction

data class LessonProposal(val subject: String, val weekday: Int, val startMinute: Int, val durationMinutes: Int, val room: String, val teacher: String?)
data class HomeworkProposal(val subject: String, val text: String, val dueDay: Long, val kind: String, val importance: Int)
data class GradeProposal(val subject: String, val value: Double, val max: Double, val day: Long, val label: String)
data class DiaryImportPlan(
    val lessons: List<LessonProposal>,
    val homework: List<HomeworkProposal>,
    val grades: List<GradeProposal>,
    val omitted: Int,
    val subjects: List<String> = emptyList(),
    val requireKnownSubjects: Boolean = false,
) {
    val size get() = lessons.size + homework.size + grades.size + subjects.size

    /** Report the confirmed entries actually inserted by the transaction. */
    suspend fun write(database: LessonDatabase): DiaryWriteResult {
        val dao = database.dao()
        val addedLessons = mutableListOf<LessonProposal>()
        val addedHomework = mutableListOf<HomeworkProposal>()
        val addedGrades = mutableListOf<GradeProposal>()
        val addedSubjects = mutableListOf<String>()
        var duplicates = 0
        var unavailable = 0
        database.withTransaction {
            val known = dao.allSubjects().associateBy { diarySubjectKey(it.name) }.toMutableMap()
            suspend fun subjectId(name: String, create: Boolean = !requireKnownSubjects): Long? {
                val key = diarySubjectKey(name)
                known[key]?.let { return it.id }
                if (!create) return null
                val inserted = SubjectEntity(name = name.trim().take(200))
                val id = dao.upsertSubject(inserted)
                known[key] = inserted.copy(id = id)
                return id
            }
            for (name in subjects) {
                if (diarySubjectKey(name) in known) duplicates++
                else {
                    subjectId(name, create = true)
                    addedSubjects += name
                }
            }
            val existingLessons = dao.allLessons().toMutableList()
            for (proposal in lessons) {
                val id = subjectId(proposal.subject)
                if (id == null) { unavailable++; continue }
                val duplicate = existingLessons.any { it.dayOfWeek == proposal.weekday && it.startMinute == proposal.startMinute &&
                    (requireKnownSubjects || it.subjectId == id) }
                if (duplicate) { duplicates++; continue }
                val entity = LessonEntity(subjectId = id, dayOfWeek = proposal.weekday, startMinute = proposal.startMinute,
                    durationMinutes = proposal.durationMinutes, room = proposal.room, teacher = proposal.teacher)
                dao.upsertLesson(entity)
                existingLessons += entity
                addedLessons += proposal
            }
            val existingHomework = dao.allHomework().toMutableList()
            for (proposal in homework) {
                val id = subjectId(proposal.subject)
                if (id == null) { unavailable++; continue }
                val duplicate = existingHomework.any { it.subjectId == id && it.dueEpochDay == proposal.dueDay && it.text.trim().equals(proposal.text.trim(), true) }
                if (duplicate) { duplicates++; continue }
                val entity = HomeworkEntity(subjectId = id, text = proposal.text, dueEpochDay = proposal.dueDay, kind = proposal.kind, importance = proposal.importance)
                dao.upsertHomework(entity)
                existingHomework += entity
                addedHomework += proposal
            }
            val existingGrades = dao.allGrades().toMutableList()
            for (proposal in grades) {
                val id = subjectId(proposal.subject)
                if (id == null) { unavailable++; continue }
                val duplicate = existingGrades.any { it.subjectId == id && it.dateEpochDay == proposal.day &&
                    it.value == proposal.value && it.maxValue == proposal.max && it.label.equals(proposal.label, true) }
                if (duplicate) { duplicates++; continue }
                val entity = GradeEntity(subjectId = id, value = proposal.value, maxValue = proposal.max, dateEpochDay = proposal.day, label = proposal.label)
                dao.upsertGrade(entity)
                existingGrades += entity
                addedGrades += proposal
            }
        }
        return DiaryWriteResult(DiaryImportPlan(addedLessons, addedHomework, addedGrades, unavailable, addedSubjects), duplicates, omitted + unavailable)
    }

    companion object {
        fun parse(answer: String, transcript: String, timetableSubjects: Map<Pair<Int, Int>, String> = emptyMap()): DiaryImportPlan =
            parseDraft(answer, transcript, timetableSubjects, false, 10).let { draft ->
                val plan = draft.toPlan()
                plan.copy(omitted = plan.omitted + draft.size - plan.size)
            }

        internal fun parseDraft(
            answer: String,
            transcript: String,
            timetable: Map<Pair<Int, Int>, String>,
            hasSchedule: Boolean,
            gradeScale: Int,
        ): DiaryDraft {
            val empty = DiaryDraft(emptyList(), emptyList(), emptyList(), gradeScale)
            if (!DiaryLayout.containsRecordedText(transcript)) return empty
            val first = answer.indexOf('{')
            val last = answer.lastIndexOf('}')
            if (first < 0 || last < first) return empty
            return runCatching {
                val root = JSONObject(answer.substring(first, last + 1))
                var omitted = root.optJSONArray("uncertain_lines")?.length() ?: 0
                val dates = transcript.lineSequence().mapNotNull(DiaryLayout::date).toSet()
                fun read(key: String, transform: (JSONObject, String, DiaryRow) -> DiaryRow?): List<DiaryRow> {
                    val items = root.optJSONArray(key) ?: return emptyList()
                    return (0 until minOf(items.length(), 80)).mapNotNull { index ->
                        val item = items.optJSONObject(index)
                        val quote = item?.optString("evidence")?.trim().orEmpty()
                        if (item == null || quote.length < 3 || item.optDouble("confidence", 0.0) !in .75..1.0 ||
                            !transcript.contains(quote, ignoreCase = true) || !DiaryLayout.containsRecordedText(quote)
                        ) {
                            omitted++
                            return@mapNotNull null
                        }
                        val weekday = item.optInt("weekday").takeIf { it in 1..7 }
                        val lessonNumber = item.optInt("lessonNumber", item.optInt("lesson_number")).takeIf { it in 1..99 }
                        val sourceDate = DiaryLayout.date(item.clean("date")).takeIf { it in dates }
                        val claimed = item.clean("subject")
                        val subject = claimed.takeIf { DiaryLayout.filled(it) && transcript.contains(it, ignoreCase = true) }
                            ?: if (weekday != null && lessonNumber != null) timetable[weekday to lessonNumber].orEmpty() else ""
                        val row = DiaryRow(weekday ?: sourceDate?.dayOfWeek?.value, lessonNumber, subject, "", "",
                            sourceDate?.toString().orEmpty())
                        transform(item, quote, row).also { if (it == null) omitted++ }
                    }.distinct()
                }
                val lessons = if (hasSchedule) emptyList() else read("lessons") { item, quote, row ->
                    if (!quoted(quote, row.subject)) null else row.copy(
                        start = item.clean("start").takeIf { quoted(quote, it) }.orEmpty(),
                        end = item.clean("end").takeIf { quoted(quote, it) }.orEmpty(),
                        room = item.clean("room").take(200).takeIf { quoted(quote, it) }.orEmpty(),
                        teacher = item.clean("teacher").take(200).takeIf { quoted(quote, it) },
                    )
                }
                val homework = read("homework") { item, quote, row ->
                    val text = item.clean("text")
                    if (!quoted(quote, text) || text.length > 20000) null else row.copy(
                        homework = text, kind = if (item.clean("kind").equals("EXAM", true)) "EXAM" else "HOMEWORK",
                        importance = item.optInt("importance", 1).coerceIn(1, 3),
                    )
                }
                val grades = read("grades") { item, quote, row ->
                    val value = item.optDouble("value", Double.NaN)
                    val max = item.optDouble("max", gradeScale.toDouble())
                    if (!value.isFinite() || !DiaryLayout.hasGrade(quote, value)) null else row.copy(
                        grade = if (max.isFinite() && max > 0) "$value/$max" else value.toString(),
                        gradeLabel = item.clean("label").take(500).takeIf { quoted(quote, it) }.orEmpty(),
                    )
                }
                DiaryDraft(lessons, homework, grades, gradeScale, omitted)
            }.getOrElse { empty.copy(omitted = 1) }
        }

        private fun JSONObject.clean(key: String) = if (isNull(key)) "" else optString(key).trim()

        private fun quoted(quote: String, value: String) =
            DiaryLayout.filled(value) && quote.contains(value, ignoreCase = true)
    }
}

data class DiaryWriteResult(val inserted: DiaryImportPlan, val duplicates: Int, val omitted: Int) {
    val added get() = inserted.size
}

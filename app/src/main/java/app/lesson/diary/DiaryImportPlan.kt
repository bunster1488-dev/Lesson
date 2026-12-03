package app.lesson.diary

import app.lesson.data.*
import org.json.JSONObject
import androidx.room.withTransaction
import java.time.LocalDate
import java.time.LocalTime

data class LessonProposal(val subject: String, val weekday: Int, val startMinute: Int, val durationMinutes: Int, val room: String, val teacher: String?)
data class HomeworkProposal(val subject: String, val text: String, val dueDay: Long, val kind: String, val importance: Int)
data class GradeProposal(val subject: String, val value: Double, val max: Double, val day: Long, val label: String)
data class DiaryImportPlan(val lessons: List<LessonProposal>, val homework: List<HomeworkProposal>, val grades: List<GradeProposal>, val omitted: Int) {
    val size get() = lessons.size + homework.size + grades.size

    /** Persist only model proposals backed by a verbatim OCR quote and explicit required fields. */
    suspend fun write(database: LessonDatabase): DiaryWriteResult {
        val dao = database.dao()
        var added = 0
        var duplicates = 0
        database.withTransaction {
            val subjects = dao.allSubjects().associateBy { it.name.trim().lowercase() }.toMutableMap()
            suspend fun subjectId(name: String): Long {
                val key = name.trim().lowercase()
                subjects[key]?.let { return it.id }
                val inserted = SubjectEntity(name = name.trim().take(200))
                val id = dao.upsertSubject(inserted)
                subjects[key] = inserted.copy(id = id)
                return id
            }
            val existingLessons = dao.allLessons().toMutableList()
            for (proposal in lessons) {
                val id = subjectId(proposal.subject)
                val duplicate = existingLessons.any { it.subjectId == id && it.dayOfWeek == proposal.weekday && it.startMinute == proposal.startMinute }
                if (duplicate) { duplicates++; continue }
                val entity = LessonEntity(subjectId = id, dayOfWeek = proposal.weekday, startMinute = proposal.startMinute,
                    durationMinutes = proposal.durationMinutes, room = proposal.room, teacher = proposal.teacher)
                dao.upsertLesson(entity); existingLessons += entity; added++
            }
            val existingHomework = dao.allHomework().toMutableList()
            for (proposal in homework) {
                val id = subjectId(proposal.subject)
                val duplicate = existingHomework.any { it.subjectId == id && it.dueEpochDay == proposal.dueDay && it.text.trim().equals(proposal.text.trim(), true) }
                if (duplicate) { duplicates++; continue }
                val entity = HomeworkEntity(subjectId = id, text = proposal.text, dueEpochDay = proposal.dueDay, kind = proposal.kind, importance = proposal.importance)
                dao.upsertHomework(entity); existingHomework += entity; added++
            }
            val existingGrades = dao.allGrades().toMutableList()
            for (proposal in grades) {
                val id = subjectId(proposal.subject)
                val duplicate = existingGrades.any { it.subjectId == id && it.dateEpochDay == proposal.day && it.value == proposal.value && it.label.equals(proposal.label, true) }
                if (duplicate) { duplicates++; continue }
                val entity = GradeEntity(subjectId = id, value = proposal.value, maxValue = proposal.max, dateEpochDay = proposal.day, label = proposal.label)
                dao.upsertGrade(entity); existingGrades += entity; added++
            }
        }
        return DiaryWriteResult(added, duplicates, omitted)
    }

    companion object {
        fun parse(answer: String, transcript: String, timetableSubjects: Map<Pair<Int, Int>, String> = emptyMap()): DiaryImportPlan {
            val json = answer.substring(answer.indexOf('{').takeIf { it >= 0 } ?: return emptyPlan(), answer.lastIndexOf('}').takeIf { it >= answer.indexOf('{') }?.plus(1) ?: return emptyPlan())
            return runCatching {
                val root = JSONObject(json)
                val lessons = mutableListOf<LessonProposal>()
                val homework = mutableListOf<HomeworkProposal>()
                val grades = mutableListOf<GradeProposal>()
                var omitted = 0
                fun supported(item: JSONObject): Boolean {
                    val quote = item.optString("evidence").trim()
                    val confidence = item.optDouble("confidence", 0.0)
                    return quote.length >= 3 && transcript.contains(quote, ignoreCase = true) && confidence >= .75
                }
                fun subject(item: JSONObject) = item.optString("subject").trim().takeIf { it.length in 1..200 }
                val lessonArray = root.optJSONArray("lessons")
                for (i in 0 until (lessonArray?.length() ?: 0)) {
                    val item = lessonArray!!.optJSONObject(i)
                    if (item == null) { omitted++; continue }
                    val name = subject(item)
                    val weekday = item.optInt("weekday", 0)
                    val start = parseTime(item.optString("start"))
                    val end = parseTime(item.optString("end"))
                    if (supported(item) && name != null && weekday in 1..7 && start != null && end != null && end > start) {
                        lessons += LessonProposal(name, weekday, start, end - start, item.optString("room").take(200), item.optString("teacher").takeIf { it.isNotBlank() }?.take(200))
                    } else omitted++
                }
                val homeworkArray = root.optJSONArray("homework")
                for (i in 0 until (homeworkArray?.length() ?: 0)) {
                    val item = homeworkArray!!.optJSONObject(i)
                    if (item == null) { omitted++; continue }
                    val weekday = item.optInt("weekday", 0)
                    val lessonNumber = item.optInt("lessonNumber", item.optInt("lesson_number", 0))
                    val name = subject(item) ?: timetableSubjects[weekday to lessonNumber]
                    val text = item.optString("text").trim()
                    val due = runCatching { LocalDate.parse(item.optString("date")).toEpochDay() }.getOrNull()
                    val kind = if (item.optString("kind").equals("EXAM", true)) "EXAM" else "HOMEWORK"
                    val importance = item.optInt("importance", 1)
                    if (supported(item) && name != null && text.isNotBlank() && text.length <= 20000 && due != null && importance in 1..3) homework += HomeworkProposal(name, text, due, kind, importance) else omitted++
                }
                val gradeArray = root.optJSONArray("grades")
                for (i in 0 until (gradeArray?.length() ?: 0)) {
                    val item = gradeArray!!.optJSONObject(i)
                    if (item == null) { omitted++; continue }
                    val name = subject(item); val value = item.optDouble("value", Double.NaN); val max = item.optDouble("max", 10.0)
                    val day = runCatching { LocalDate.parse(item.optString("date")).toEpochDay() }.getOrNull()
                    val label = item.optString("label").take(500)
                    if (supported(item) && name != null && value.isFinite() && max.isFinite() && max > 0 && value in 0.0..max && day != null) grades += GradeProposal(name, value, max, day, label) else omitted++
                }
                omitted += root.optJSONArray("uncertain_lines")?.length() ?: 0
                DiaryImportPlan(lessons.distinct(), homework.distinct(), grades.distinct(), omitted)
            }.getOrElse { emptyPlan(1) }
        }

        private fun emptyPlan(omitted: Int = 0) = DiaryImportPlan(emptyList(), emptyList(), emptyList(), omitted)
        private fun parseTime(value: String): Int? = runCatching {
            val t = LocalTime.parse(value.trim())
            t.hour * 60 + t.minute
        }.getOrNull()
    }
}

data class DiaryWriteResult(val added: Int, val duplicates: Int, val omitted: Int)

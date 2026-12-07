package app.lesson.diary

import app.lesson.data.lessonDate
import app.lesson.data.lessonMonth
import app.lesson.data.parseLessonDate
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val jsonFence = Regex("""(?is)^\s*```(?:json)?\s*(.*?)\s*```\s*$""")

internal fun decodeRemoteDiaryRows(response: String, referenceDate: LocalDate = LocalDate.now()): List<DiaryRow>? {
    if (response.length > 80_000) return null
    val body = jsonFence.matchEntire(response)?.groupValues?.get(1) ?: response
    val token = runCatching {
        val reader = JSONTokener(body)
        reader.nextValue().takeIf { reader.nextClean() == '\u0000' }
    }.getOrNull()
    val page = token as? JSONObject
    val rows = when (token) {
        is JSONObject -> page?.optJSONArray("rows")
        is JSONArray -> token
        else -> null
    } ?: return null
    val pageMonth = page?.diaryMonth()
    val pageYear = page?.diaryInteger("year", 1900..2100)
    val extracted = (0 until minOf(rows.length(), 80)).mapNotNull { index ->
        val row = rows.optJSONObject(index) ?: return@mapNotNull null
        fun text(field: String, limit: Int) = (row.opt(field) as? String).orEmpty().trim().take(limit)
        val subject = text("subject", 200).takeIf(DiaryLayout::filled).orEmpty()
        val homework = text("homework", 3000).takeIf(DiaryLayout::filled).orEmpty()
        val grade = row.opt("grade").let { value ->
            when (value) {
                is Number -> value.toString()
                is String -> value.trim()
                else -> ""
            }
        }.let(DiaryLayout::gradeCell)
        if (subject.isEmpty() && homework.isEmpty() && grade.isEmpty()) return@mapNotNull null
        val weekday = row.diaryInteger("weekday", 1..7)
        val dayOfMonth = row.diaryInteger("dayOfMonth", 1..31)
        val month = row.diaryMonth() ?: pageMonth
        val year = row.diaryInteger("year", 1900..2100) ?: pageYear
        val rawDate = text("date", 40)
        val resolvedYear = year ?: referenceDate.year
        val day = parseLessonDate(rawDate, resolvedYear)
            ?: if (month != null && dayOfMonth != null) lessonDate(resolvedYear, month, dayOfMonth) else null
        val draftDate = when {
            day != null -> day.toString()
            rawDate.isNotEmpty() -> rawDate
            month != null && dayOfMonth != null -> "$dayOfMonth.$month.$resolvedYear"
            else -> ""
        }
        val entry = DiaryRow(
            weekday = day?.dayOfWeek?.value ?: weekday,
            number = row.diaryInteger("number", 1..30),
            subject = subject,
            homework = homework,
            grade = grade,
            date = draftDate,
            start = text("start", 5).takeIf { diaryMinute(it) != null }.orEmpty(),
            end = text("end", 5).takeIf { diaryMinute(it) != null }.orEmpty(),
            room = text("room", 200).takeIf(DiaryLayout::filled).orEmpty(),
        )
        entry to month?.let { YearMonth.of(resolvedYear, it) }
    }
    val weeks = extracted.mapNotNull { (entry, _) ->
        parseLessonDate(entry.date)?.let { it.minusDays(it.dayOfWeek.value.toLong() - 1) }
    }.distinct()
    val referenceWeek = when (weeks.size) {
        0 -> referenceDate
        1 -> weeks.single()
        else -> null
    }
    return extracted.map { (entry, month) ->
        val suggestion = if (entry.date.isBlank() && month != null && referenceWeek != null) {
            diaryWeekDate(entry.weekday, month.monthValue, month.year, referenceWeek)
        } else null
        if (suggestion == null) entry else entry.copy(date = suggestion.toString(), dateSuggested = true)
    }.distinct()
}

private fun JSONObject.diaryMonth(): Int? = opt("month").let { value ->
    when (value) {
        is Int -> value.takeIf { it in 1..12 }
        is String -> lessonMonth(value)
        else -> null
    }
}

private fun JSONObject.diaryInteger(field: String, allowed: IntRange): Int? {
    val value = opt(field)
    return (value as? Int ?: (value as? String)?.trim()?.toIntOrNull())?.takeIf { it in allowed }
}

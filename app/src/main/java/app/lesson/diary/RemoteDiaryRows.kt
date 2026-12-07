package app.lesson.diary

import java.time.LocalDate
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

private val numericGrade = Regex("""\d{1,2}(?:[.,]\d{1,2})?(?:\s*/\s*\d{1,2}(?:[.,]\d{1,2})?)?""")
private val jsonFence = Regex("""(?is)^\s*```(?:json)?\s*(.*?)\s*```\s*$""")
private val fullDate = Regex("""\d{4}-\d{2}-\d{2}""")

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
    val pageMonth = page?.diaryInteger("month", 1..12)
    val pageYear = page?.diaryInteger("year", 1900..2100)
    return (0 until minOf(rows.length(), 80)).mapNotNull { index ->
        val row = rows.optJSONObject(index) ?: return@mapNotNull null
        fun text(field: String, limit: Int) = (row.opt(field) as? String).orEmpty().trim().take(limit)
        val subject = text("subject", 200).takeIf(DiaryLayout::filled).orEmpty()
        val homework = text("homework", 3000).takeIf(DiaryLayout::filled).orEmpty()
        val grade = text("grade", 20).takeIf(numericGrade::matches).orEmpty()
        if (subject.isEmpty() && homework.isEmpty() && grade.isEmpty()) return@mapNotNull null
        val weekday = row.diaryInteger("weekday", 1..7)
        val dayOfMonth = row.diaryInteger("dayOfMonth", 1..31)
        val month = row.diaryInteger("month", 1..12) ?: pageMonth
        val year = row.diaryInteger("year", 1900..2100) ?: pageYear
        val explicitDate = (row.opt("date") as? String)?.trim()?.takeIf(fullDate::matches)
        val day = explicitDate?.let(DiaryLayout::date)
            ?: diaryCalendarDate(year, month, dayOfMonth, weekday, referenceDate)
        DiaryRow(
            weekday = day?.dayOfWeek?.value ?: weekday,
            number = row.diaryInteger("number", 1..30),
            subject = subject,
            homework = homework,
            grade = grade,
            date = day?.toString() ?: if (month != null && dayOfMonth != null) {
                "${dayOfMonth.toString().padStart(2, '0')}.${month.toString().padStart(2, '0')}"
            } else "",
            start = text("start", 5).takeIf { diaryMinute(it) != null }.orEmpty(),
            end = text("end", 5).takeIf { diaryMinute(it) != null }.orEmpty(),
            room = text("room", 200).takeIf(DiaryLayout::filled).orEmpty(),
        )
    }.distinct()
}

private fun JSONObject.diaryInteger(field: String, allowed: IntRange): Int? {
    val value = opt(field)
    return (value as? Int ?: (value as? String)?.toIntOrNull())?.takeIf { it in allowed }
}

private fun diaryCalendarDate(year: Int?, month: Int?, day: Int?, weekday: Int?, anchor: LocalDate): LocalDate? {
    if (month == null || day == null) return null
    fun matchingDate(year: Int) = runCatching { LocalDate.of(year, month, day) }.getOrNull()
        ?.takeIf { weekday == null || it.dayOfWeek.value == weekday }
    if (year != null) return matchingDate(year)
    if (weekday == null) return null
    return (anchor.year - 1..anchor.year + 1).mapNotNull(::matchingDate)
        .singleOrNull { abs(it.toEpochDay() - anchor.toEpochDay()) <= 180 }
}

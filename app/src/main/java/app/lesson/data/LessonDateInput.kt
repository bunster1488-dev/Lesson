package app.lesson.data

import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

private val isoDateInput = Regex("""\d{4}-\d{2}-\d{2}""")
private val numericDateInput = Regex("""(\d{1,2})\s*([./-])\s*(\d{1,2})(?:\s*\2\s*(\d{4}))?""")
private val namedDateInput = Regex("""(\d{1,2})\.?\s+([\p{L}\p{M}]+)(?:\s+(\d{4}))?""")
private val dateInputMonths = buildMap {
    for (locale in listOf(Locale.ENGLISH, Locale.forLanguageTag("ru"), Locale.forLanguageTag("ro"))) {
        for (month in Month.entries) {
            for (style in listOf(TextStyle.FULL, TextStyle.FULL_STANDALONE)) {
                put(month.getDisplayName(style, locale).lowercase(Locale.ROOT), month.value)
            }
        }
    }
}

internal fun lessonDate(year: Int, month: Int, day: Int): LocalDate? =
    runCatching { LocalDate.of(year, month, day) }.getOrNull()?.takeIf { it.year in 1..9999 }

internal fun lessonMonth(input: String): Int? {
    val value = input.trim().trimEnd('.').lowercase(Locale.ROOT)
    return value.toIntOrNull()?.takeIf { it in 1..12 } ?: dateInputMonths[value]
}

internal fun parseLessonDate(input: String, defaultYear: Int = LocalDate.now().year): LocalDate? {
    val value = input.trim()
    if (isoDateInput.matches(value)) {
        return lessonDate(value.take(4).toInt(), value.substring(5, 7).toInt(), value.takeLast(2).toInt())
    }
    numericDateInput.matchEntire(value)?.destructured?.let { (day, _, month, year) ->
        return lessonDate(year.toIntOrNull() ?: defaultYear, month.toInt(), day.toInt())
    }
    namedDateInput.matchEntire(value)?.destructured?.let { (day, name, year) ->
        val month = lessonMonth(name) ?: return null
        return lessonDate(year.toIntOrNull() ?: defaultYear, month, day.toInt())
    }
    return null
}

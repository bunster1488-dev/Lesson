package app.lesson.data

import java.time.LocalDate
import java.util.Locale

object ScheduleChangeParser {
    private val classPattern = Regex("(?i)(?<!\\w)([0-9]{1,2}\\s*[А-ЯA-Z])(?!\\w)")
    private val lessonPattern = Regex("(?i)(?:урок|пара|ур\\.)\\s*(?:№\\s*)?([0-9]{1,2})|(?<!\\d)([0-9]{1,2})\\s*(?:урок|пара|ур\\.)")
    private val lessonRangePattern = Regex("(?i)(?:урок(?:и|а|ов)?|пары?)\\s*(?:№\\s*)?([0-9]{1,2})\\s*[-–—]\\s*([0-9]{1,2})|([0-9]{1,2})\\s*[-–—]\\s*([0-9]{1,2})\\s*(?:урок(?:и|а|ов)?|пары?)")
    private val dottedDate = Regex("(?<!\\d)([0-3]?\\d)\\.([01]?\\d)(?:\\.([0-9]{4}))?(?!\\d)")
    private val isoDate = Regex("(?<!\\d)(20\\d{2})-([01]\\d)-([0-3]\\d)(?!\\d)")

    fun parse(text: String, selectedClass: String, defaultDate: LocalDate, lessonCount: Int): List<ScheduleChangeEntity> {
        require(text.length <= 12000)
        val documentDate = dateIn(text, defaultDate)
        val fallbackClass = selectedClass.trim().uppercase(Locale.ROOT)
        val parsed = text.lineSequence().map(String::trim).filter(String::isNotBlank).mapNotNull { line ->
            val lower = line.lowercase(Locale.ROOT)
            val className = classPattern.find(line)?.groupValues?.get(1)?.replace(Regex("\\s+"), "")?.uppercase(Locale.ROOT) ?: fallbackClass
            if (className.isBlank()) return@mapNotNull null
            val rangeMatch = lessonRangePattern.find(line)
            val rangeStart = rangeMatch?.let { (it.groupValues[1].ifBlank { it.groupValues[3] }).toIntOrNull() }
            val rangeEnd = rangeMatch?.let { (it.groupValues[2].ifBlank { it.groupValues[4] }).toIntOrNull() }
            val explicitNumber = lessonPattern.find(line)?.let { (it.groupValues[1].ifBlank { it.groupValues[2] }).toIntOrNull() } ?: rangeStart
            val home = listOf("домой", "всем домой", "можно идти").any(lower::contains)
            val lastLesson = lower.contains("последн") && lower.contains("урок")
            val number = explicitNumber ?: if ((lastLesson || home) && lessonCount > 0) lessonCount else return@mapNotNull null
            val lineDate = if (line.contains("завтра", true) || line.contains("сегодня", true) || dottedDate.containsMatchIn(line) || isoDate.containsMatchIn(line)) dateIn(line, defaultDate) else documentDate
            val kind = when {
                home -> "HOME"
                (lower.contains("отмен") || lower.contains("не будет")) && (lower.contains("урок") || explicitNumber != null) -> "CANCELLED"
                lower.contains("кабинет") || lower.contains("аудитор") -> "ROOM_CHANGE"
                lower.contains("замен") || lower.contains("вместо") -> "REPLACEMENT"
                else -> return@mapNotNull null
            }
            val replacement = Regex("(?i)(?:вместо|замена(?:\\s+по)?|будет)\\s*[:—-]?\\s*([^,;.!]+)")
                .find(line)?.groupValues?.get(1)?.trim()?.take(200).orEmpty()
            val room = Regex("(?i)(?:кабинет|аудитор(?:ия|ии)?|каб\\.)\\s*№?\\s*([0-9A-Za-zА-Яа-я-]+)")
                .find(line)?.groupValues?.get(1)?.take(100).orEmpty()
            ScheduleChangeEntity(
                epochDay = lineDate.toEpochDay(), className = className,
                lessonNumber = number.coerceIn(1, 30), throughLessonNumber = (if (kind == "CANCELLED") rangeEnd ?: number else number).coerceIn(number.coerceIn(1, 30), 30), kind = kind,
                replacementSubject = replacement, room = room, note = line.take(1000), sourceText = line.take(12000)
            )
        }.toList()
        return parsed.distinctBy { Triple(it.epochDay, it.className, it.lessonNumber) }.take(100)
    }

    private fun dateIn(text: String, fallback: LocalDate): LocalDate {
        if (text.contains("завтра", ignoreCase = true)) return fallback.plusDays(1)
        if (text.contains("сегодня", ignoreCase = true)) return fallback
        isoDate.find(text)?.let { match ->
            return runCatching { LocalDate.of(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt()) }.getOrNull() ?: fallback
        }
        dottedDate.find(text)?.let { match ->
            val year = match.groupValues[3].toIntOrNull() ?: fallback.year
            return runCatching { LocalDate.of(year, match.groupValues[2].toInt(), match.groupValues[1].toInt()) }.getOrNull() ?: fallback
        }
        return fallback
    }
}

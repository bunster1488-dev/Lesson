package app.lesson.diary

import java.util.Locale
import kotlin.math.abs

/** Match a clear, one-letter OCR error to an existing subject without filling a missing cell. */
internal fun matchDiarySubject(read: String, subjects: List<String>): String {
    val word = read.trim().lowercase(Locale.ROOT)
    if (word.length < 4 || !word.all(Char::isLetter)) return read
    val byName = subjects.map(String::trim).filter(String::isNotEmpty).distinct().groupBy { it.lowercase(Locale.ROOT) }
    if (word in byName) return byName.getValue(word).singleOrNull() ?: read
    return byName.entries.singleOrNull { (known, _) ->
        known.first() == word.first() && known.last() == word.last() && oneEditApart(known, word)
    }?.value?.singleOrNull() ?: read
}

private fun oneEditApart(first: String, second: String): Boolean {
    if (abs(first.length - second.length) > 1) return false
    if (first.length == second.length) return first.indices.count { first[it] != second[it] } == 1
    val (shorter, longer) = if (first.length < second.length) first to second else second to first
    val difference = shorter.indices.firstOrNull { shorter[it] != longer[it] } ?: return true
    return shorter.regionMatches(difference, longer, difference + 1, shorter.length - difference)
}

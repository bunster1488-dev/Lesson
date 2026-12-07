package app.lesson.diary

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

private val subjectWords = Regex("""[\p{L}\p{M}]+""")
private val accentMarks = Regex("""\p{M}+""")
private val subjectAliases = listOf(
    "рум румын румынский rom pym romana romanian",
    "мат матем математика mat matem matematica math mathematics",
    "алг алгебра alg algebra",
    "геом геометрия geom geometrie geometry",
    "рус русский rusa rus russian",
    "англ английский eng engl engleza english",
    "франц французский fr franceza french",
    "био биол биология bio biol biologie biology",
    "физ физика fiz fizica physics",
    "хим химия chim chimie chem chemistry",
    "ист исто история ist istorie hist history",
    "гео геог география geo geografie geography",
    "инф информ информатика inf info informatica computing",
    "лит литература lit literatura literature",
    "муз музыка muz muzica music",
).map { group -> group.split(' ').map(::subjectKey).toSet() }
// Full subject names are preserved as recognized; only short aliases bridge scripts and languages.
private val abbreviatedSubjectAliases = setOf(
    "рум", "румын", "rom", "pym", "мат", "матем", "mat", "matem", "math",
    "алг", "alg", "геом", "geom", "рус", "rus", "англ", "eng", "engl", "франц",
    "био", "биол", "bio", "biol", "физ", "fiz", "хим", "chim", "chem",
    "ист", "исто", "ist", "hist", "гео", "геог", "geo", "инф", "информ",
    "inf", "info", "лит", "lit", "муз", "muz",
)
private val genericSubjectWords = setOf("язык", "limba", "литература", "literatura")

private fun subjectKey(value: String): String =
    accentMarks.replace(Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD), "")

internal fun diarySubjectKey(name: String): String = name.trim().lowercase(Locale.ROOT)

/** Resolve a clear short name or a one-letter OCR error against the existing subjects. */
internal fun matchDiarySubject(read: String, subjects: List<String>): String {
    val word = subjectKey(read.trim().trimEnd('.'))
    val byName = subjects.map(String::trim).filter(String::isNotEmpty).distinct().groupBy(::subjectKey)
    if (word in byName) return byName.getValue(word).singleOrNull() ?: read
    if (word.length < 3 || !word.all(Char::isLetter)) return read
    val aliases = if (word in abbreviatedSubjectAliases) subjectAliases.firstOrNull { word in it } else null
    val shortened = byName.filterKeys { known ->
        val tokens = subjectWords.findAll(known).map { it.value }.toList()
        (known.startsWith(word) && word !in genericSubjectWords) ||
            tokens.any { it.length > 3 && it.startsWith(word) && it !in genericSubjectWords } ||
            (aliases != null && tokens.any { it in aliases })
    }.values.flatten()
    if (shortened.isNotEmpty()) return shortened.singleOrNull() ?: read
    if (word.length < 4) return read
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

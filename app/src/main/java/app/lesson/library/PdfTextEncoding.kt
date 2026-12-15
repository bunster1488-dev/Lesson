package app.lesson.library

private val windows1251 = charset("windows-1251")
private const val wordCharacter = "[\\p{L}\\p{M}]"
private val westernWord = Regex("(?<!$wordCharacter)(?:×(?=[¸à-ÿ]))?[¨¸À-ÖØ-ÿ]+(?!$wordCharacter)")
private const val cyrillicVowels = "аеёиоуыэюя"
private const val cyrillicSingleWords = "авикосуя"

/** Some PDF fonts expose Windows-1251 letters as Latin-1; other fonts on the page may be correct. */
internal fun repairPdfCyrillic(text: String): String {
    if (!text.hasRepairCandidate()) return text
    val words = westernWord.findAll(text).toList()
    val decoded = words.map { it.value.toByteArray(Charsets.ISO_8859_1).toString(windows1251) }
    val likelyGarbled = decoded.map { it.looksLikeCyrillicWord() }
    if (likelyGarbled.none { it }) return text

    return buildString(text.length) {
        var previousEnd = 0
        for (index in words.indices) {
            val range = words[index].range
            val candidate = decoded[index]
            // Accept short Cyrillic words only beside a longer garbled word on the same line.
            val repair = likelyGarbled[index] || candidate.looksLikeShortCyrillicWord() && (
                index > 0 && likelyGarbled[index - 1] && text.sameLineNeighbors(words[index - 1].range, range) ||
                    index < words.lastIndex && likelyGarbled[index + 1] && text.sameLineNeighbors(range, words[index + 1].range)
            )
            if (repair) {
                append(text, previousEnd, range.first)
                append(candidate)
                previousEnd = range.last + 1
            }
        }
        append(text, previousEnd, text.length)
    }
}

// A repair needs at least one three-letter word. This superset of westernWord
// includes × (Ч) and both forms of Ё; shorter words alone never trigger repair.
private fun String.hasRepairCandidate(): Boolean {
    var run = 0
    for (char in this) {
        if (char in 'À'..'ÿ' || char == '¨' || char == '¸') {
            if (++run == 3) return true
        } else run = 0
    }
    return false
}

private fun String.sameLineNeighbors(left: IntRange, right: IntRange): Boolean =
    (left.last + 1 until right.first).all { this[it] == ' ' || this[it] == '\t' }

private fun String.looksLikeCyrillicWord(): Boolean {
    if (length < 3 || lowercase().toSet().size < 3) return false
    if (all(Char::isUpperCase)) return true
    return drop(1).all(Char::isLowerCase) && any { it.lowercaseChar() in cyrillicVowels }
}

private fun String.looksLikeShortCyrillicWord(): Boolean = when (length) {
    1 -> first() in cyrillicSingleWords
    2 -> last().isLowerCase() && any { it.lowercaseChar() in cyrillicVowels }
    else -> false
}

package app.lesson.ai

import java.util.Locale

/** Small verified offline phrasebook for direct language questions the tiny local model can miss. */
internal object LessonTutorFastAnswers {
    private data class Phrase(val source: String, val translations: Map<String, String>)

    private val phrases = listOf(
        Phrase("спокойной ночи", mapOf("de" to "Gute Nacht", "en" to "Good night", "ro" to "Noapte bună", "fr" to "Bonne nuit")),
        Phrase("доброе утро", mapOf("de" to "Guten Morgen", "en" to "Good morning", "ro" to "Bună dimineața", "fr" to "Bonjour")),
        Phrase("добрый день", mapOf("de" to "Guten Tag", "en" to "Good afternoon", "ro" to "Bună ziua", "fr" to "Bonjour")),
        Phrase("добрый вечер", mapOf("de" to "Guten Abend", "en" to "Good evening", "ro" to "Bună seara", "fr" to "Bonsoir")),
        Phrase("до свидания", mapOf("de" to "Auf Wiedersehen", "en" to "Goodbye", "ro" to "La revedere", "fr" to "Au revoir")),
        Phrase("спасибо", mapOf("de" to "Danke", "en" to "Thank you", "ro" to "Mulțumesc", "fr" to "Merci")),
        Phrase("пожалуйста", mapOf("de" to "Bitte", "en" to "Please", "ro" to "Te rog", "fr" to "S'il vous plaît"))
    )

    fun answer(question: String, lessonContext: String?): String? {
        val normalized = question.lowercase(Locale.ROOT).replace('ё', 'е')
        val hasTranslationIntent = listOf("как будет", "переведи", "перевод", "по-немецки", "по немецки", "на немецком", "на английском", "на румынском", "на французском")
            .any(normalized::contains)
        if (!hasTranslationIntent) return null
        val target = when {
            listOf("немец", "german", "deutsch").any(normalized::contains) || lessonContext.orEmpty().contains("немец", true) -> "de"
            listOf("англий", "english").any(normalized::contains) -> "en"
            listOf("румын", "romanian").any(normalized::contains) || lessonContext.orEmpty().contains("румын", true) -> "ro"
            listOf("француз", "french").any(normalized::contains) -> "fr"
            else -> return null
        }
        val phrase = phrases.firstOrNull { normalized.contains(it.source) } ?: return null
        return phrase.translations[target]?.let { "$it — «${phrase.source}»." }
    }
}

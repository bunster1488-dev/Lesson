package app.lesson.system

import java.util.Locale

internal object WearChatWebSearch {
    private val explicit = Regex(
        "search (?:on )?the (?:web|internet)|look (?:it|this) up|find (?:it )?online|" +
            "(?:найди|поищи|проверь|посмотри) (?:в интернете|в сети)|" +
            "caută (?:pe internet|pe web|online)|verifică online",
    )
    private val current = Regex(
        "(?<![\\p{L}])(?:latest|current|today|now|recent|news|weather forecast|сегодня|сейчас|последние|новости|" +
            "актуальный|текущий|прогноз погоды|astăzi|azi|acum|actuale|ultimele|știri|prognoza meteo)(?![\\p{L}])",
    )

    fun requested(question: String, automatic: Boolean): Boolean {
        val normalized = question.lowercase(Locale.ROOT)
        return explicit.containsMatchIn(normalized) || (automatic && current.containsMatchIn(normalized))
    }
}

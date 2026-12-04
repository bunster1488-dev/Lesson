package app.lesson.data

import org.json.JSONArray
import org.json.JSONObject

internal data class HomeworkStep(val text: String, val done: Boolean = false)

internal object HomeworkSteps {
    const val limit = 12
    const val textLimit = 240

    fun encode(steps: List<HomeworkStep>): String = JSONArray().apply {
        steps.forEach { put(JSONObject().put("text", it.text).put("done", it.done)) }
    }.toString()

    fun decode(value: String): List<HomeworkStep> {
        val rows = JSONArray(value)
        require(rows.length() <= limit)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val text = row.get("text") as String
            require(text.isNotBlank() && text.length <= textLimit && '\n' !in text && '\r' !in text)
            HomeworkStep(text, row.get("done") as Boolean)
        }
    }

    fun fromEditor(text: String, existing: List<HomeworkStep>): List<HomeworkStep> {
        val previous = existing.groupBy { it.text }.mapValues { (_, steps) -> ArrayDeque(steps) }
        return text.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct()
            .take(limit).map { title -> previous[title]?.removeFirstOrNull() ?: HomeworkStep(title) }.toList()
    }

    fun parseSuggestion(answer: String): List<String> = runCatching {
        val raw = answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val rows = JSONArray(raw)
        require(rows.length() in 1..limit)
        List(rows.length()) { (rows.get(it) as String).trim() }
            .also { values -> require(values.all { it.isNotBlank() && it.length <= textLimit && '\n' !in it && '\r' !in it }) }
            .distinct()
    }.getOrDefault(emptyList())
}

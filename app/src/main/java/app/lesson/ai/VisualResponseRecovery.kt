package app.lesson.ai

import org.json.JSONObject

internal object VisualResponseRecovery {
    private const val MAX_CHARS = 24_000
    private val envelope = Regex("""^\{\s*"blocks"\s*:\s*\[""")
    private val markdownJson = Regex("""^(```|~~~)[ \t]*(?:json)?[ \t]*\r?\n""", RegexOption.IGNORE_CASE)
    private val closingFence = Regex("""\r?\n(?:```|~~~)[ \t]*$""")

    fun normalize(response: String): String {
        val text = response.trim()
        val opening = markdownJson.find(text) ?: return text
        return text.substring(opening.range.last + 1).replace(closingFence, "").trim()
    }

    /** Recover whole, individually validated prose blocks even when the following scene is incomplete. */
    fun explanation(response: String, spec: AiPromptSpec, sources: List<StudySnippet>): String {
        val text = normalize(response).take(MAX_CHARS)
        val start = envelope.find(text)?.range?.last
        if (start == null) {
            if (text.any { it in "{}[]" } || text.startsWith("```") || text.startsWith("~~~")) return ""
            return AiContextEngine.checkTextCitations(text.take(1200), sources)
        }
        val paragraphs = mutableListOf<String>()
        var depth = 0
        var blockStart = -1
        var quoted = false
        var escaped = false
        for (index in start + 1 until text.length) {
            val character = text[index]
            if (quoted) {
                when {
                    escaped -> escaped = false
                    character == '\\' -> escaped = true
                    character == '"' -> quoted = false
                }
                continue
            }
            when (character) {
                '"' -> quoted = true
                '{', '[' -> {
                    if (depth == 0) blockStart = index
                    if (++depth > 8) break
                }
                '}', ']' -> {
                    if (depth == 0) break
                    if (--depth == 0 && blockStart >= 0) {
                        val block = text.substring(blockStart, index + 1)
                        val content = runCatching {
                            val parsed = AiResponseValidator.parse("{\"blocks\":[$block]}", spec, sources)
                            parsed.blocks.single().content as? AiBlockContent.Text
                        }.getOrNull()
                        content?.text?.takeUnless(::looksLikeStructure)?.let(paragraphs::add)
                        if (paragraphs.size >= 3) break
                    }
                }
            }
        }
        return paragraphs.joinToString("\n\n")
    }

    fun withExplanation(result: AiStructuredResult, text: String): AiStructuredResult {
        val visual = result.blocks.single { it.kind == AiBlockKind.VISUAL }
        val paragraphs = result.blocks.filter { block ->
            (block.content as? AiBlockContent.Text)?.text?.let { !looksLikeStructure(it) } == true
        }
        val explanation = if (text.isNotBlank()) listOf(AiBlock(AiBlockKind.PARAGRAPH,
            AiBlockContent.Text(text), null, null)) else paragraphs
        return result.copy(blocks = explanation + visual)
    }

    fun repairInput(question: String, failed: String, language: String): String = JSONObject()
        .put("question", question.take(760))
        .put("language", language)
        .put("candidate", normalize(failed).take(1100))
        .toString()

    private fun looksLikeStructure(value: String): Boolean {
        val trimmed = normalize(value)
        return trimmed.startsWith("{") || trimmed.startsWith("[{") || "\"blocks\"" in trimmed ||
            "\"spec\"" in trimmed || trimmed.startsWith("```") || trimmed.startsWith("~~~")
    }
}

package app.lesson.ai

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal enum class AiSourceKind {
    TEXTBOOK, NOTE, PHOTO, ASSIGNMENT, EXAM, TEST_RESULT, WEAK_TOPIC, MISTAKE, LESS_CARD, WEB, TEACHER, DOCUMENT
}

/** PDF position is zero-based. A printed page label is independent and is never inferred from it. */
internal data class AiPage(val pdfIndex: Int, val printedLabel: String? = null) : java.io.Serializable {
    init {
        require(pdfIndex in 0..100_000 && (printedLabel?.length ?: 0) <= 24)
    }
    val filePage get() = pdfIndex + 1
}

internal data class AiSourceRef(
    val kind: AiSourceKind,
    val objectId: String,
    val title: String,
    val page: AiPage? = null,
    val section: String? = null,
) : java.io.Serializable {
    init {
        require(objectId.matches(Regex("[a-zA-Z0-9_.:-]{1,96}")) && title.isNotBlank() && title.length <= 160)
        require((kind == AiSourceKind.TEXTBOOK) == (page != null))
        require(section == null || (page != null && section.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){0,3}"))))
    }
    val id get() = "${kind.name.lowercase(java.util.Locale.ROOT)}:$objectId" +
        (page?.let { ":${it.pdfIndex}" } ?: "") + (section?.let { ":section:$it" } ?: "")
}

internal enum class AiDifficulty { FOUNDATION, STANDARD, ADVANCED }

internal data class ChatTextbook(
    val id: Long,
    val sendFullPdf: Boolean = false,
    val fullScan: Boolean = true,
) {
    init { require(id > 0) }
}

internal data class AiStudyContext(
    val subject: String = "",
    val schoolClass: String = "",
    val language: String = "",
    val topic: String = "",
    val paragraph: String = "",
    val difficulty: AiDifficulty? = null,
    val minutes: Int? = null,
    val sources: List<AiSourceRef> = emptyList(),
    val textbook: ChatTextbook? = null,
    val searchLibrary: Boolean = true,
)

/** Material provided by a caller or loaded from existing storage after the user selects its reference. */
internal data class AiSourceMaterial(val ref: AiSourceRef, val excerpt: String, val ocr: Boolean = false)

internal object AiContextEngine {
    const val MAX_SELECTED = 3
    const val MAX_PACK_SOURCES = 8
    const val MAX_EXCERPT = 420

    fun selected(context: AiStudyContext, available: List<AiSourceMaterial>, limit: Int = MAX_SELECTED): List<AiSourceMaterial> {
        val byId = available.associateBy { it.ref.id }
        return context.sources.distinctBy { it.id }.take(limit).mapNotNull { ref ->
            byId[ref.id]?.takeIf { it.excerpt.isNotBlank() }?.let {
                val max = if (limit > MAX_SELECTED && ref.kind in setOf(AiSourceKind.TEACHER, AiSourceKind.DOCUMENT)) 1000 else MAX_EXCERPT
                it.copy(excerpt = it.excerpt.take(max))
            }
        }
    }

    fun userMessage(
        question: String, context: AiStudyContext, history: List<Pair<String, String>>, attachmentText: String,
        studentAnswer: String? = null, historyLimit: Int = 3, smartToday: SmartTodayTutorInput? = null,
        compactSmartToday: Boolean = false,
    ): String {
        val payload = AiContextCodec.details(if (compactSmartToday) context.copy(topic = context.topic.take(80)) else context)
            // UI drafts are capped separately. The existing diary entry point also passes bounded OCR.
            .put("question", question.trim().take(24_000))
        studentAnswer?.let { payload.put("studentAnswer", it.trim().take(4000)) }
        smartToday?.let { payload.put("smartToday", it.data(compactSmartToday)) }
        if (history.isNotEmpty()) payload.put("recentExchanges", JSONArray().apply {
            history.takeLast(historyLimit).forEach { (q, a) ->
                put(JSONObject().put("question", q.take(if (compactSmartToday) 140 else 400))
                    .put("answer", a.take(if (compactSmartToday) 160 else 600)))
            }
        })
        if (attachmentText.isNotBlank()) payload.put("attachmentData", attachmentText.take(if (compactSmartToday) 900 else 6_000))
        return payload.toString()
    }

    fun cacheKey(spec: AiPromptSpec, provider: String, message: String, snippets: List<StudySnippet>): String =
        digest(JSONArray(listOf(spec.mode.key, spec.version, AiPromptRegistry.BASE_VERSION, provider, message,
            NotesRetriever.renderContext(snippets))).toString())

    /** Named citations must match a supplied source. Quotes
     * are displayed as sourced only when the literal text can be found in its supplied excerpt. */
    fun checkTextCitations(answer: String, snippets: List<StudySnippet>): String {
        val valid = snippets.mapNotNull { it.sourceId }.toSet()
        val citation = Regex("""\[((?:textbook|note|photo|assignment|exam|test_result|weak_topic|mistake|less_card|web|teacher|document):[a-zA-Z0-9_.:-]+)]""")
        val quotedCitation = Regex("""[«“"]([^«»“”"\n]{3,500})[»”"]\s*(${citation.pattern})""")
        val checkedQuotes = quotedCitation.replace(answer) { match ->
            val link = citation.matchEntire(match.groupValues[2]) ?: return@replace match.value
            val key = link.groupValues[1]
            val source = snippets.firstOrNull { it.sourceId == key }
            if (source != null && verifiesQuote(match.groupValues[1], source)) match.value
            else "…"
        }
        return citation.replace(checkedQuotes) { match ->
            if (match.groupValues[1] in valid) match.value else ""
        }
    }

    fun verifiesQuote(quote: String, source: StudySnippet): Boolean {
        val normalizedQuote = normalQuote(quote)
        return normalizedQuote.isNotEmpty() && if (source.ocr) {
            source.text.lineSequence().any { "[?]" !in it && normalizedQuote in normalQuote(it) }
        } else normalizedQuote in normalQuote(source.text)
    }

    private fun normalQuote(text: String) = text.replace(Regex("\\s+"), " ").trim()

    private fun digest(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

internal object AiContextCodec {
    fun details(value: AiStudyContext) = JSONObject().apply {
        fun field(key: String, text: String, max: Int) {
            text.trim().take(max).takeIf(String::isNotBlank)?.let { put(key, it) }
        }
        field("subject", value.subject, 100)
        field("class", value.schoolClass, 24)
        field("language", value.language, 16)
        field("topic", value.topic, 240)
        field("paragraph", value.paragraph, 24)
        value.difficulty?.let { put("difficulty", it.name) }
        value.minutes?.takeIf { it in 1..180 }?.let { put("minutes", it) }
    }

    fun encode(value: AiStudyContext) = details(value).apply {
        if (!value.searchLibrary) put("searchLibrary", false)
        value.textbook?.let {
            put("textbook", JSONObject().put("id", it.id).put("sendFullPdf", it.sendFullPdf)
                .apply { if (!it.fullScan) put("fullScan", false) })
        }
    }.put("sources", JSONArray().apply {
        value.sources.distinctBy { it.id }.take(AiContextEngine.MAX_PACK_SOURCES).forEach { ref ->
            put(JSONObject().put("kind", ref.kind.name).put("objectId", ref.objectId).put("title", ref.title).apply {
                ref.page?.let { put("pdfIndex", it.pdfIndex).put("printedLabel", it.printedLabel) }
                ref.section?.let { put("section", it) }
            })
        }
    })

    fun decode(json: JSONObject?): AiStudyContext {
        if (json == null) return AiStudyContext()
        val sources = json.optJSONArray("sources") ?: JSONArray()
        return AiStudyContext(
            json.optString("subject").take(100), json.optString("class").take(24), json.optString("language").take(16),
            json.optString("topic").take(240), json.optString("paragraph").take(24),
            AiDifficulty.entries.firstOrNull { it.name == json.optString("difficulty") },
            (json.opt("minutes") as? Int)?.takeIf { it in 1..180 },
            (0 until minOf(sources.length(), AiContextEngine.MAX_PACK_SOURCES)).mapNotNull { index ->
                val ref = sources.optJSONObject(index) ?: return@mapNotNull null
                runCatching {
                    val page = (ref.opt("pdfIndex") as? Int)?.let {
                        AiPage(it, (ref.opt("printedLabel") as? String)?.take(24))
                    }
                    AiSourceRef(AiSourceKind.valueOf(ref.getString("kind")), ref.getString("objectId"), ref.getString("title"), page,
                        ref.opt("section") as? String)
                }.getOrNull()
            }.distinctBy { it.id },
            json.optJSONObject("textbook")?.let { book ->
                book.optLong("id").takeIf { it > 0 }?.let { ChatTextbook(it, book.optBoolean("sendFullPdf"), book.optBoolean("fullScan", true)) }
            },
            searchLibrary = json.optBoolean("searchLibrary", true),
        )
    }
}

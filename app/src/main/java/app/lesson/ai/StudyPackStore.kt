package app.lesson.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.studyPacksDataStore by preferencesDataStore("lesson-study-packs")

internal class StudyPackStore(context: Context) {
    private val data = context.applicationContext.studyPacksDataStore
    private val key = stringPreferencesKey("packs-v1")
    val packs = data.data.map { StudyPackCodec.decode(it[key]) }

    suspend fun save(pack: StudyPack) = data.edit { prefs ->
        val packs = StudyPackCodec.decode(prefs[key])
        require(packs.size < StudyPackCodec.MAX_PACKS || packs.any { it.id == pack.id }) { "PACK_LIMIT" }
        prefs[key] = StudyPackCodec.encode(listOf(pack) + packs.filterNot { it.id == pack.id })
    }

    suspend fun update(id: String, transform: (StudyPack) -> StudyPack) = data.edit { prefs ->
        val packs = StudyPackCodec.decode(prefs[key])
        prefs[key] = StudyPackCodec.encode(packs.map { if (it.id == id) transform(it) else it })
    }

    suspend fun delete(id: String) = data.edit { prefs ->
        prefs[key] = StudyPackCodec.encode(StudyPackCodec.decode(prefs[key]).filterNot { it.id == id })
    }
}

internal object StudyPackCodec {
    const val MAX_PACKS = 30
    const val MAX_BLOCKS = 36
    private const val MAX_SERIALIZED = 8_000_000

    fun encode(packs: List<StudyPack>): String = JSONArray(packs.map(::encodePack)).toString().also {
        require(it.length <= MAX_SERIALIZED) { "PACK_LIMIT" }
    }

    fun decode(raw: String?): List<StudyPack> {
        if (raw.isNullOrBlank() || raw.length > MAX_SERIALIZED) return emptyList()
        val items = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until minOf(items.length(), MAX_PACKS))
            .mapNotNull { runCatching { decodePack(items.getJSONObject(it)) }.getOrNull() }
            .distinctBy(StudyPack::id)
    }

    private fun encodePack(pack: StudyPack) = JSONObject()
        .put("id", pack.id).put("title", pack.title).put("context", AiContextCodec.encode(pack.context))
        .put("deadline", pack.deadline).put("blocks", JSONArray(pack.blocks.map(::encodeBlock)))
        .put("attachments", JSONArray(pack.attachments.map {
            JSONObject().put("uri", it.uri).put("name", it.name).put("mimeType", it.mimeType)
                .put("pdfPage", it.pdfPage).put("sourceId", it.sourceId)
        }))
        .put("attempts", JSONArray(pack.attempts.map {
            JSONObject().put("question", it.questionIndex).put("answer", JSONArray(it.answer))
                .put("verdict", it.verdict.name).put("feedback", it.feedback)
        }))
        .put("run", pack.run?.let {
            JSONObject().put("mode", it.mode.name).put("position", it.position)
                .put("indices", JSONArray(it.indices)).put("attemptStart", it.attemptStart)
        })

    fun encodeBlock(block: AiBlock) = JSONObject()
        .put("kind", block.kind.name).put("sourceId", block.sourceId).put("imageSourceId", block.imageSourceId).apply {
            if (block.topicId.isNotBlank()) put("topicId", block.topicId)
            block.difficulty?.let { put("difficulty", it.name) }
            when (val content = block.content) {
                is AiBlockContent.Text -> put("text", content.text)
                is AiBlockContent.Items -> put("items", JSONArray(content.items))
                is AiBlockContent.Card -> put("front", content.front).put("back", content.back)
                is AiBlockContent.Quiz -> {
                    put("question", content.question).put("options", JSONArray(content.options)).put("correctIndex", content.correctIndex)
                    if (content.explanation.isNotBlank()) put("explanation", content.explanation)
                }
                is AiBlockContent.Open -> put("question", content.question).put("acceptable", JSONArray(content.acceptable)).put("explanation", content.explanation)
                is AiBlockContent.Match -> put("pairs", JSONArray(content.pairs.map { JSONArray(listOf(it.first, it.second)) })).put("explanation", content.explanation)
                is AiBlockContent.Table -> put("headers", JSONArray(content.headers)).put("rows", JSONArray(content.rows.map(::JSONArray)))
                is AiBlockContent.Visual -> put("spec", content.scene.json())
                is AiBlockContent.Chart -> put("labels", JSONArray(content.labels)).put("values", JSONArray(content.values))
                is AiBlockContent.Evaluation -> put("status", content.status).put("feedback", content.feedback)
                is AiBlockContent.PlanStep, is AiBlockContent.Recognition, is AiBlockContent.MathComment,
                is AiBlockContent.HomeworkAction, is AiBlockContent.DeckSuggestion ->
                    error("This result mode is not a Study Pack block")
            }
        }

    private fun decodePack(json: JSONObject): StudyPack {
        val ctx = AiContextCodec.decode(json.optJSONObject("context"))
        val attachments = json.getJSONArray("attachments").items(8) { entry ->
            val data = getJSONObject(entry)
            val uri = data.getString("uri")
            require(uri.startsWith("content://") && uri.length <= 2048)
            AiChatAttachment(uri, data.getString("name").take(160), data.getString("mimeType").take(120),
                data.optInt("pdfPage").takeIf { it > 0 }, data.opt("sourceId") as? String)
        }.filter { attachment -> attachment.sourceId != null && ctx.sources.any { it.id == attachment.sourceId } }
        val sources = ctx.sources.map { StudySnippet(0L, it.title, "", explicitRef = it) }
        val imageIds = attachments.mapNotNull { it.sourceId }.toSet()
        val spec = AiPromptRegistry[AiMode.STUDY_PACK]
        val blocks = json.getJSONArray("blocks").items(MAX_BLOCKS) { getJSONObject(it) }.chunked(6).flatMap { chunk ->
            AiResponseValidator.parse(JSONObject().put("blocks", JSONArray(chunk)).toString(),
                spec, sources, imageIds = imageIds).blocks
        }
        require(blocks.isNotEmpty())
        val attempts = json.getJSONArray("attempts").items(240) {
            val item = getJSONObject(it)
            val index = item.getInt("question")
            require(index in blocks.indices && StudyPackRules.isQuestion(blocks[index]))
            val answers = item.getJSONArray("answer").items(6) { a -> getString(a).take(2000) }
            StudyPackAttempt(index, answers, StudyPackVerdict.valueOf(item.getString("verdict")), item.optString("feedback").take(600))
        }
        val run = json.optJSONObject("run")?.let { item ->
            val indices = item.getJSONArray("indices").items(MAX_BLOCKS) { getInt(it) }
            require(indices.isNotEmpty() && indices.distinct().size == indices.size &&
                indices.all { it in blocks.indices && StudyPackRules.isQuestion(blocks[it]) })
            val position = item.getInt("position")
            val start = item.getInt("attemptStart")
            require(position in 0..indices.size && start >= 0 && start + position <= attempts.size)
            require(attempts.drop(start).take(position).map { it.questionIndex } == indices.take(position))
            StudyPackRun(StudyPackMode.valueOf(item.getString("mode")), indices, position, start)
        }
        return StudyPack(json.getString("id").take(64), json.getString("title").take(240), ctx, json.getString("deadline"),
            blocks, attempts, run, attachments)
    }

    private fun <T> JSONArray.items(limit: Int, decode: JSONArray.(Int) -> T): List<T> {
        require(length() <= limit)
        return List(length()) { decode(it) }
    }
}

package app.lesson.system

import android.util.AtomicFile
import app.lesson.ai.AiContextCodec
import app.lesson.ai.ChatTurn
import java.io.File
import java.io.FileNotFoundException
import org.json.JSONArray
import org.json.JSONObject

/** Private retry state. Old admissions remain as tombstones after their response is deleted. */
internal class WearChatJournal(path: File) {
    private val file = AtomicFile(path)
    private var entries: Map<String, Entry>? = null

    data class Archive(val chatId: String, val turn: ChatTurn)
    data class Reply(
        val frame: String, val quiz: WearChatContent.Quiz? = null, val gradedQuiz: String? = null,
        val archive: Archive? = null, val offeredModels: List<String> = emptyList(),
    )
    data class Entry(val selection: Long?, val operation: String?, val reply: Reply? = null, val threadId: String? = null)
    enum class Decision { NEW, REPLAY, REJECTED }

    fun find(id: String, now: Long): Entry? =
        if (validTime(id, now)) read()[id] else null

    fun admit(id: String, selection: Long, operation: String, now: Long, threadId: String? = null): Decision {
        if (!validTime(id, now)) return Decision.REJECTED
        val all = read()
        if (id in all) return Decision.REPLAY
        val oldest = now - WearChatWire.REQUEST_RETENTION_MS
        val recent = all.filterKeys { checkNotNull(WearChatWire.createdAt(it)) >= oldest }.toMutableMap()
        if (recent.size >= MAX_REQUESTS) return Decision.REJECTED
        recent[id] = Entry(selection, operation, threadId = threadId)
        write(recent)
        return Decision.NEW
    }

    fun complete(id: String, selection: Long, reply: Reply) {
        val all = read()
        val entry = checkNotNull(all[id])
        check(entry.selection == selection && entry.reply == null)
        check(reply.frame.toByteArray(Charsets.UTF_8).size in 1..WearChatWire.MAX_FRAME_BYTES)
        if (reply.offeredModels.isNotEmpty()) check(
            entry.operation == WearChatAction.MODEL_LIST.name && entry.threadId != null &&
                validateOffer(reply.frame, reply.offeredModels),
        )
        write(all + (id to entry.copy(reply = reply)))
    }

    fun markArchived(id: String) {
        val all = read()
        val entry = checkNotNull(all[id])
        val reply = checkNotNull(entry.reply)
        if (reply.archive != null) write(all + (id to entry.copy(reply = reply.copy(archive = null))))
    }

    fun grade(quizId: String, selection: Long, now: Long, threadId: String? = null): Reply? =
        read().entries.firstNotNullOfOrNull { (id, entry) ->
            entry.reply?.takeIf {
                entry.selection == selection && entry.threadId == threadId && it.gradedQuiz == quizId && validTime(id, now)
            }
        }

    fun offeredModel(listId: String, selection: Long, threadId: String, choice: Int, now: Long): String? =
        find(listId, now)?.takeIf {
            it.selection == selection && it.threadId == threadId && it.operation == WearChatAction.MODEL_LIST.name
        }?.reply?.offeredModels?.getOrNull(choice)

    private fun validateOffer(frame: String, offered: List<String>): Boolean {
        val packet = JSONObject(frame)
        return packet.optString("kind") == WearChatKind.MODELS.name &&
            packet.optJSONArray("choices")?.length() == offered.size && offered.size in 1..4 &&
            offered.distinct().size == offered.size && offered.all { WearChatContent.validModelId(it) }
    }

    fun discardOtherReplies(selection: Long) {
        val all = read()
        val clean = all.mapValues { (_, entry) ->
            if (entry.selection == selection) entry else entry.copy(reply = null)
        }
        if (clean != all) write(clean)
    }

    private fun read(): Map<String, Entry> {
        entries?.let { return it }
        val lines = try {
            file.openRead().bufferedReader().use { it.lineSequence().take(MAX_REQUESTS + 1).toList() }
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists()) throw error
            emptyList()
        }
        check(lines.size <= MAX_REQUESTS)
        return lines.associate { line ->
            check(line.length <= MAX_RECORD_CHARS)
            if (line.startsWith('{')) {
                val record = JSONObject(line)
                val id = record.getString("id")
                val selection = record.optLong("selection").takeIf(WearChatWire::validSelection)
                val operation = record.optString("operation").ifEmpty { null }
                val threadId = if (record.has("threadId")) record.getString("threadId").also {
                    check(WearChatWire.validThread(it))
                } else null
                val quiz = record.optJSONObject("quiz")?.let {
                    WearChatContent.Quiz(it.getInt("correct"), it.getInt("choices"), it.getString("explanation"), it.getString("language"))
                }
                val reply = record.optJSONObject("frame")?.toString()?.let {
                    check(it.toByteArray(Charsets.UTF_8).size in 1..WearChatWire.MAX_FRAME_BYTES)
                    val archive = record.optJSONObject("archive")?.let { pending ->
                        Archive(pending.getString("chatId"), ChatTurn("wear-$id", pending.getString("question"),
                            pending.getString("answer"), AiContextCodec.decode(pending.optJSONObject("context")),
                            wearCloudProvider = pending.optString("wearCloudProvider").takeIf(String::isNotEmpty)))
                    }
                    val offered = record.optJSONArray("offeredModels")?.let { ids ->
                        check(ids.length() in 1..4)
                        List(ids.length(), ids::getString).also { options ->
                            check(operation == WearChatAction.MODEL_LIST.name && threadId != null && validateOffer(it, options))
                        }
                    }.orEmpty()
                    Reply(it, quiz, record.optString("gradedQuiz").ifEmpty { null }, archive, offered)
                }
                check(WearChatWire.createdAt(id) != null)
                id to Entry(selection, operation, reply, threadId)
            } else {
                check(WearChatWire.createdAt(line) != null)
                line to Entry(null, null)
            }
        }.also { check(it.size == lines.size); entries = it }
    }

    private fun write(next: Map<String, Entry>) {
        val serialized = buildString {
            next.forEach { (id, entry) ->
                val record = JSONObject().put("id", id)
                entry.selection?.let { record.put("selection", it) }
                entry.operation?.let { record.put("operation", it) }
                entry.threadId?.let { record.put("threadId", it) }
                entry.reply?.let { reply ->
                    record.put("frame", JSONObject(reply.frame))
                    reply.gradedQuiz?.let { record.put("gradedQuiz", it) }
                    if (reply.offeredModels.isNotEmpty()) record.put("offeredModels", JSONArray(reply.offeredModels))
                    reply.quiz?.let {
                        record.put("quiz", JSONObject().put("correct", it.correct).put("choices", it.choices)
                            .put("explanation", it.explanation).put("language", it.language))
                    }
                    reply.archive?.let {
                        record.put("archive", JSONObject().put("chatId", it.chatId)
                            .put("question", it.turn.question).put("answer", it.turn.answer)
                            .put("context", AiContextCodec.encode(it.turn.context)).apply {
                                it.turn.wearCloudProvider?.let { id -> put("wearCloudProvider", id) }
                            })
                    }
                }
                val line = record.toString()
                check(line.length <= MAX_RECORD_CHARS)
                appendLine(line)
            }
        }.toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(serialized)
            // AtomicFile.finishWrite may report a failed sync or rename via logs alone.
            stream.fd.sync()
        } catch (error: Throwable) {
            runCatching { file.failWrite(stream) }
            throw error
        }
        entries = null
        file.finishWrite(stream)
        check(file.openRead().use { it.readBytes() }.contentEquals(serialized))
        entries = next
    }

    private fun validTime(id: String, now: Long): Boolean =
        WearChatWire.createdAt(id)?.let { now - it in -300_000L..WearChatWire.REQUEST_RETENTION_MS } == true

    private companion object {
        const val MAX_REQUESTS = 512
        const val MAX_RECORD_CHARS = 32_768
    }
}

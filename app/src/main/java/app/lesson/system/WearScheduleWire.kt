package app.lesson.system

import org.json.JSONObject
import java.util.UUID

internal object WearScheduleWire {
    const val MAX_SNAPSHOT_CHARS = 24576
    const val CHUNK_CHARS = 96
    const val MAX_FRAME_BYTES = 800

    enum class Transfer(val partType: String, val ackType: String, val maxChars: Int) {
        SCHEDULE("SCHEDULE_PART", "SCHEDULE_ACK", MAX_SNAPSHOT_CHARS),
        STUDY("STUDY_PART", "STUDY_ACK", WearStudyStore.MAX_SHELF_CHARS),
    }

    fun shortText(input: String, maxChars: Int): String =
        input.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ").trim().take(maxChars)
            .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }

    // FNV-1a over UTF-16 code units, also implemented by the Vela receiver.
    fun checksum(text: String): String {
        var hash = 0x811c9dc5u
        text.forEach { unit -> hash = (hash xor unit.code.toUInt()) * 0x01000193u }
        return hash.toString(16).padStart(8, '0')
    }

    fun frames(
        revision: Long, body: String, messageId: String = UUID.randomUUID().toString(),
        transfer: Transfer = Transfer.SCHEDULE,
    ): List<ByteArray> {
        require(revision > 0 && body.length in 1..transfer.maxChars)
        val chunks = ArrayList<String>()
        var from = 0
        while (from < body.length) {
            var to = (from + CHUNK_CHARS).coerceAtMost(body.length)
            if (to < body.length && body[to - 1].isHighSurrogate() && body[to].isLowSurrogate()) to--
            chunks.add(body.substring(from, to))
            from = to
        }
        val checksum = checksum(body)
        return chunks.mapIndexed { index, part ->
            JSONObject().put("schemaVersion", 1).put("messageType", transfer.partType)
                .put("messageId", messageId).put("revision", revision).put("index", index)
                .put("count", chunks.size).put("checksum", checksum).put("payload", part)
                .toString().toByteArray(Charsets.UTF_8).also { check(it.size <= MAX_FRAME_BYTES) }
        }
    }

    enum class AckResult(val countKey: String) {
        MALFORMED("ack-malformed"),
        UNRELATED_MESSAGE("ack-unrelated-message"),
        SCHEMA_MISMATCH("ack-schema-mismatch"),
        MESSAGE_ID_MISMATCH("ack-message-id-mismatch"),
        REVISION_MISMATCH("ack-revision-mismatch"),
        CHECKSUM_MISMATCH("ack-checksum-mismatch"),
        MATCHED("ack-matched"),
    }

    fun ackResult(
        data: ByteArray, messageId: String, revision: Long, checksum: String, transfer: Transfer = Transfer.SCHEDULE,
    ): AckResult {
        if (data.size > MAX_FRAME_BYTES) return AckResult.MALFORMED
        val message = runCatching { JSONObject(data.toString(Charsets.UTF_8)) }.getOrNull()
            ?: return AckResult.MALFORMED
        val type = message.optString("messageType")
        return when {
            type.isEmpty() -> AckResult.MALFORMED
            type != transfer.ackType -> AckResult.UNRELATED_MESSAGE
            message.optInt("schemaVersion") != 1 -> AckResult.SCHEMA_MISMATCH
            message.optString("messageId") != messageId -> AckResult.MESSAGE_ID_MISMATCH
            message.optLong("revision") != revision -> AckResult.REVISION_MISMATCH
            message.optString("checksum") != checksum -> AckResult.CHECKSUM_MISMATCH
            else -> AckResult.MATCHED
        }
    }

    fun studyReady(data: ByteArray): Boolean =
        data.size <= MAX_FRAME_BYTES && runCatching {
            val value = JSONObject(data.toString(Charsets.UTF_8))
            value.length() == 2 && value.optInt("schemaVersion") == 1 && value.optString("messageType") == "STUDY_READY"
        }.getOrDefault(false)
}

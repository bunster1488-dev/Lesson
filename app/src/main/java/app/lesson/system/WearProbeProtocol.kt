package app.lesson.system

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.IOException
import java.io.StringReader
import java.io.StringWriter
import java.nio.ByteBuffer
import java.nio.CharBuffer

internal enum class WearProbeMessageType { PING, PONG, TEXT, ACK, READY }

internal data class WearProbeMessage(
    val type: WearProbeMessageType,
    val id: String,
    val text: String? = null
)

internal object WearProbeProtocol {
    const val VERSION = 1
    const val MAX_FRAME_BYTES = 1024
    const val MAX_TEXT_BYTES = 120
    const val TEST_TEXT = "Lesson link test"
    private val idPattern = Regex("[A-Za-z0-9_-]{1,64}")

    fun encode(message: WearProbeMessage): ByteArray {
        require(isValid(message))
        val output = StringWriter()
        JsonWriter(output).use { json ->
            json.beginObject()
            json.name("schemaVersion").value(VERSION.toLong())
            json.name("messageType").value(message.type.name)
            json.name("messageId").value(message.id)
            message.text?.let {
                json.name("payload").beginObject().name("text").value(it).endObject()
            }
            json.endObject()
        }
        return output.toString().toByteArray(Charsets.UTF_8).also {
            require(it.size <= MAX_FRAME_BYTES)
        }
    }

    fun decode(bytes: ByteArray): WearProbeMessage? {
        if (bytes.size !in 1..MAX_FRAME_BYTES) return null
        return try {
            val raw = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            JsonReader(StringReader(raw)).use { json -> readMessage(json) }
        } catch (_: IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun readMessage(json: JsonReader): WearProbeMessage? {
        val fields = mutableSetOf<String>()
        var schemaVersion: Double? = null
        var type: WearProbeMessageType? = null
        var id: String? = null
        var text: String? = null

        json.beginObject()
        while (json.hasNext()) {
            val name = json.nextName()
            if (!fields.add(name)) return null
            when (name) {
                "schemaVersion" -> {
                    if (json.peek() != JsonToken.NUMBER) return null
                    schemaVersion = json.nextDouble()
                }
                "messageType" -> {
                    val typeName = json.readString() ?: return null
                    type = WearProbeMessageType.entries.firstOrNull { it.name == typeName }
                }
                "messageId" -> id = json.readString()
                "payload" -> text = json.readTextPayload() ?: return null
                else -> return null
            }
        }
        json.endObject()
        if (json.peek() != JsonToken.END_DOCUMENT || schemaVersion != VERSION.toDouble()) return null
        val message = WearProbeMessage(type ?: return null, id ?: return null, text)
        return message.takeIf(::isValid)
    }

    private fun JsonReader.readTextPayload(): String? {
        beginObject()
        if (!hasNext() || nextName() != "text") return null
        val text = readString() ?: return null
        if (hasNext()) return null
        endObject()
        return text
    }

    private fun JsonReader.readString(): String? =
        if (peek() == JsonToken.STRING) nextString() else null

    private fun isValid(message: WearProbeMessage): Boolean {
        if (!idPattern.matches(message.id)) return false
        if (message.type != WearProbeMessageType.TEXT) return message.text == null
        val text = message.text ?: return false
        return try {
            Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text)).remaining() <= MAX_TEXT_BYTES
        } catch (_: IOException) {
            false
        }
    }
}

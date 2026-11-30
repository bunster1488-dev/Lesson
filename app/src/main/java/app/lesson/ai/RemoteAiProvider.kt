package app.lesson.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** OpenAI Chat Completions compatible HTTPS adapter; endpoint/model/key are supplied by the user. */
internal class RemoteAiProvider(
    private val config: RemoteAiConfig,
    private val cancelled: AtomicBoolean
) : AiProvider {
    @Volatile private var connection: HttpURLConnection? = null

    override fun generate(prompt: String, snippets: List<StudySnippet>, onContext: (List<StudySnippet>) -> Unit, onPartial: (String) -> Unit): String {
        if (cancelled.get()) throw CancellationException()
        val selected = snippets.take(NotesRetriever.MAX_SOURCES)
        onContext(selected)
        val fullPrompt = NotesRetriever.prompt(prompt, selected)
        val base = config.endpoint.trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val payload = JSONObject()
            .put("model", config.model)
            .put("temperature", 0.4)
            .put("max_tokens", 1024)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", fullPrompt)))
            .toString()
        val request = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connection = this
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        try {
            request.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (cancelled.get()) throw CancellationException()
            val status = request.responseCode
            val body = (if (status in 200..299) request.inputStream else request.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
                throw IOException("AI API ($status): ${message.ifBlank { "проверьте ключ, модель и квоту" }.take(180)}")
            }
            val choices = JSONObject(body).optJSONArray("choices") ?: throw IOException("AI API вернул пустой ответ.")
            val content = choices.optJSONObject(0)?.optJSONObject("message")?.opt("content")
            val answer = when (content) {
                is String -> content
                is JSONArray -> buildString {
                    for (i in 0 until content.length()) append(content.optJSONObject(i)?.optString("text").orEmpty())
                }
                else -> ""
            }.trim()
            if (answer.isBlank()) throw IOException("AI API вернул пустой текст.")
            if (cancelled.get()) throw CancellationException()
            onPartial(answer)
            return answer
        } finally {
            connection = null
            request.disconnect()
        }
    }

    override fun cancel() {
        cancelled.set(true)
        connection?.disconnect()
    }

    override fun close() { connection?.disconnect() }
}

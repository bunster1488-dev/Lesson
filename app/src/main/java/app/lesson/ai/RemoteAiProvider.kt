package app.lesson.ai

import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** OpenAI Chat Completions compatible HTTPS adapter; endpoint/model/key are supplied by the user. */
internal class RemoteAiProvider(
    private val config: RemoteAiConfig,
    private val cancelled: AtomicBoolean,
    private val pageImages: List<RemoteBookPageImage> = emptyList(),
    private val chatImages: List<RemoteChatImage> = emptyList(),
    private val singleRequest: Boolean = false,
    private val rawPrompt: Boolean = false,
    private val responseTokenLimit: Int = 1024,
    private val diaryVision: Boolean = false,
    private val onRetry: (Int, Long) -> Unit = { _, _ -> },
) : AiProvider {
    @Volatile private var connection: HttpURLConnection? = null

    override fun generate(prompt: String, snippets: List<StudySnippet>, onContext: (List<StudySnippet>) -> Unit, onPartial: (String) -> Unit): String {
        if (cancelled.get()) throw CancellationException()
        val selected = snippets.take(NotesRetriever.MAX_SOURCES)
        onContext(selected)
        val fullPrompt = if (rawPrompt) prompt else NotesRetriever.prompt(prompt, selected)
        val base = config.endpoint.trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val content = if (pageImages.isEmpty() && chatImages.isEmpty()) fullPrompt else JSONArray().put(JSONObject().put("type", "text").put("text", fullPrompt)).apply {
            pageImages.take(MAX_BOOK_IMAGES).forEach { page ->
                put(JSONObject().put("type", "text").put("text", "Imported textbook page ${page.pageNumber + 1}: ${page.title}"))
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${Base64.encodeToString(page.jpegBytes, Base64.NO_WRAP)}")))
            }
            chatImages.take(MAX_CHAT_IMAGES).forEach { image ->
                put(JSONObject().put("type", "text").put("text", "User attachment: ${image.name.take(160)}"))
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${Base64.encodeToString(image.jpegBytes, Base64.NO_WRAP)}")))
            }
        }
        fun payload(messageContent: Any) = JSONObject()
            .put("model", config.model)
            .put("temperature", if (rawPrompt) 0.0 else 0.4)
            .put("max_tokens", responseTokenLimit)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", messageContent)))
            .apply { if (diaryVision) configureOpenRouterOcr(endpoint, this) }
            .toString()
        var requestPayload = payload(content)
        var visionFallbackTried = false
        var attempt = 0
        while (true) {
            if (cancelled.get()) throw CancellationException()
            var request: HttpURLConnection? = null
            try {
                request = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connection = this
                    requestMethod = "POST"
                    if (singleRequest) instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = if (singleRequest && !diaryVision) 45_000 else 90_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                }
                request.outputStream.use { it.write(requestPayload.toByteArray(Charsets.UTF_8)) }
                if (cancelled.get()) throw CancellationException()
                val status = request.responseCode
                val body = (if (status in 200..299) request.inputStream else request.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
                    val failure = request.httpFailure(status, error)
                    if (singleRequest) throw failure
                    if (chatImages.isNotEmpty() && status in setOf(400, 404, 415, 422)) throw failure
                    if (!failure.retryable && chatImages.isEmpty() && pageImages.isNotEmpty() && !visionFallbackTried && status in setOf(400, 404)) {
                        visionFallbackTried = true
                        requestPayload = payload(fullPrompt)
                        onRetry(0, 0)
                        continue
                    }
                    // The user explicitly keeps this request alive until a model responds.
                    // Retrying uses capped backoff, and the visible Stop control can cancel it.
                    attempt++
                    val delay = RetryPolicy.delayMillis(attempt, request.getHeaderField("Retry-After"))
                    onRetry(attempt, delay)
                    cancellableDelay(delay)
                    continue
                }
                val response = runCatching { JSONObject(body) }.getOrElse {
                    throw RemoteAiResponseException("AI API вернул некорректный ответ.")
                }
                if (singleRequest) response.optJSONObject("error")?.let { error ->
                    val code = error.optInt("code")
                    if (code in 400..599) throw request.httpFailure(code, error)
                    throw RemoteAiResponseException("AI API вернул ошибку вместо результата.")
                }
                val choices = response.optJSONArray("choices") ?: throw RemoteAiResponseException("AI API вернул пустой ответ.")
                val choice = choices.optJSONObject(0)
                val responseContent = choice?.optJSONObject("message")?.opt("content")
                val answer = when (responseContent) {
                    is String -> responseContent
                    is JSONArray -> buildString {
                        for (i in 0 until responseContent.length()) append(responseContent.optJSONObject(i)?.optString("text").orEmpty())
                    }
                    else -> ""
                }.trim()
                if (diaryVision && choice?.optString("finish_reason") == "length") {
                    throw RemoteAiResponseException("AI API исчерпал лимит ответа.", truncated = true)
                }
                if (answer.isBlank()) throw RemoteAiResponseException("AI API вернул пустой текст.")
                if (cancelled.get()) throw CancellationException()
                onPartial(answer)
                return answer
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: RemoteAiHttpException) {
                throw error
            } catch (error: RemoteAiResponseException) {
                if (singleRequest) throw error
                if (cancelled.get()) throw CancellationException()
                attempt++
                val delay = RetryPolicy.delayMillis(attempt, null)
                onRetry(attempt, delay)
                cancellableDelay(delay)
            } catch (error: IOException) {
                if (singleRequest) throw error
                if (cancelled.get()) throw CancellationException()
                attempt++
                val delay = RetryPolicy.delayMillis(attempt, null)
                onRetry(attempt, delay)
                cancellableDelay(delay)
            } finally {
                if (connection === request) connection = null
                request?.disconnect()
            }
        }
    }

    private fun cancellableDelay(delayMillis: Long) {
        var remaining = delayMillis
        while (remaining > 0) {
            if (cancelled.get()) throw CancellationException()
            val slice = minOf(remaining, 250L)
            try { Thread.sleep(slice) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw CancellationException() }
            remaining -= slice
        }
    }

    override fun cancel() {
        cancelled.set(true)
        connection?.disconnect()
    }

    override fun close() { connection?.disconnect() }
}

internal data class RemoteBookPageImage(val title: String, val pageNumber: Int, val jpegBytes: ByteArray)

private fun HttpURLConnection.httpFailure(status: Int, error: JSONObject?): RemoteAiHttpException {
    val metadata = error?.optJSONObject("metadata")
    val metadataHeaders = metadata?.optJSONObject("headers")
    fun header(name: String): String? = getHeaderField(name)?.takeIf { it.isNotBlank() }
        ?: metadataHeaders?.let { headers ->
            headers.keys().asSequence().firstOrNull { it.equals(name, ignoreCase = true) }
                ?.let { headers.optString(it).takeIf(String::isNotBlank) }
        }
    val message = error?.optString("message").orEmpty()
    return RemoteAiHttpException(
        status, "AI API ($status): ${message.ifBlank { "проверьте ключ, модель и квоту" }.take(180)}",
        retryAfter = header("Retry-After"),
        rateLimitReset = header("X-RateLimit-Reset"),
        limitSource = metadata?.optString("limit_source").orEmpty().ifBlank { metadata?.optString("reason").orEmpty() },
        errorCode = error?.optString("code").orEmpty(),
        providerMessage = message.take(300),
    )
}

internal class RemoteAiHttpException(
    val status: Int,
    message: String,
    val retryAfter: String? = null,
    val rateLimitReset: String? = null,
    val limitSource: String = "",
    val errorCode: String = "",
    val providerMessage: String = "",
) : IOException(message) {
    val retryable = status == 408 || status == 409 || status == 425 || status == 429 || status in 500..599
}

internal class RemoteAiResponseException(message: String, val truncated: Boolean = false) : IOException(message)

internal fun configureOpenRouterOcr(endpoint: String, payload: JSONObject) {
    if (URL(endpoint).host.equals("openrouter.ai", ignoreCase = true)) {
        payload.put("reasoning", JSONObject().put("enabled", false))
    }
}

internal object RetryPolicy {
    fun delayMillis(attempt: Int, retryAfter: String?): Long {
        val headerMillis = retryAfter?.trim()?.toLongOrNull()?.times(1000L)
        return (headerMillis ?: (1000L shl (attempt - 1).coerceIn(0, 6))).coerceIn(1000L, 60_000L)
    }
}

private const val MAX_BOOK_IMAGES = 2
        private const val MAX_CHAT_IMAGES = 4

package app.lesson.ai

import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.io.BufferedReader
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
    private val allowBookTextFallback: Boolean = true,
    private val textbookPdf: RemoteTextbookPdf? = null,
    private val rawPrompt: Boolean = false,
    private val responseTokenLimit: Int = 1024,
    private val diaryVision: Boolean = false,
    private val systemPrompt: String? = null,
    private val streamText: Boolean = false,
    private val onRetry: (Int, Long) -> Unit = { _, _ -> },
) : AiProvider {
    @Volatile private var connection: HttpURLConnection? = null

    override fun generate(prompt: String, snippets: List<StudySnippet>, onContext: (List<StudySnippet>) -> Unit, onPartial: (String) -> Unit): String {
        if (cancelled.get()) throw CancellationException()
        val selected = snippets.take(if (systemPrompt == null) NotesRetriever.MAX_SOURCES else AiContextEngine.MAX_PACK_SOURCES)
        onContext(selected)
        val fullPrompt = when {
            systemPrompt != null -> NotesRetriever.sourceData(prompt, selected)
            rawPrompt -> prompt
            else -> NotesRetriever.prompt(prompt, selected)
        }
        val base = config.endpoint.trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val streaming = streamText && URL(endpoint).host.lowercase(java.util.Locale.ROOT) in STREAMING_HOSTS
        val content = if (pageImages.isEmpty() && chatImages.isEmpty() && textbookPdf == null) fullPrompt else JSONArray().put(JSONObject().put("type", "text").put("text", fullPrompt)).apply {
            pageImages.take(MAX_BOOK_IMAGES).forEach { page ->
                put(JSONObject().put("type", "text").put("text", "PDF file page ${page.pageNumber}: ${page.title}"))
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${Base64.encodeToString(page.jpegBytes, Base64.NO_WRAP)}")))
            }
            textbookPdf?.let { pdf ->
                check(supportsFullTextbook(endpoint))
                put(JSONObject().put("type", "file").put("file", JSONObject()
                    .put("filename", pdf.name)
                    .put("file_data", "data:application/pdf;base64,${Base64.encodeToString(pdf.bytes, Base64.NO_WRAP)}")))
            }
            chatImages.take(MAX_CHAT_IMAGES).forEach { image ->
                put(JSONObject().put("type", "text").put("text",
                    JSONObject().put("attachment", image.name.take(160)).put("imageSourceId", image.sourceId).toString()))
                put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${Base64.encodeToString(image.jpegBytes, Base64.NO_WRAP)}")))
            }
        }
        fun payload(messageContent: Any) = JSONObject()
            .put("model", config.model)
            .put("temperature", if (rawPrompt) 0.0 else 0.4)
            .put("max_tokens", responseTokenLimit)
            .put("messages", JSONArray().apply {
                systemPrompt?.let { put(JSONObject().put("role", "system").put("content", it)) }
                put(JSONObject().put("role", "user").put("content", messageContent))
            })
            .apply {
                if (streaming) put("stream", true)
                if (diaryVision) configureOpenRouterOcr(endpoint, this)
                if (textbookPdf != null) put("plugins", JSONArray().put(
                    JSONObject().put("id", "file-parser").put("pdf", JSONObject().put("engine", "cloudflare-ai"))))
            }
            .toString()
        var requestPayload = payload(content)
        var visionFallbackTried = false
        var attempt = 0
        var streamed = false
        while (true) {
            if (cancelled.get()) throw CancellationException()
            var request: HttpURLConnection? = null
            try {
                request = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connection = this
                    requestMethod = "POST"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = if (singleRequest && !diaryVision) 45_000 else 90_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", if (streaming) "text/event-stream, application/json" else "application/json")
                }
                request.outputStream.use { it.write(requestPayload.toByteArray(Charsets.UTF_8)) }
                if (cancelled.get()) throw CancellationException()
                val status = request.responseCode
                if (status in 200..299 && request.contentType?.startsWith("text/event-stream", ignoreCase = true) == true) {
                    return request.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                        RemoteAiStream.read(input, cancelled) { partial ->
                            streamed = true
                            onPartial(partial)
                        }
                    }
                }
                val body = (if (status in 200..299) request.inputStream else request.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readBounded() }.orEmpty()
                if (status !in 200..299) {
                    val error = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
                    val rejectedImage = rejectsRemoteMedia(status, error?.optString("message").orEmpty())
                    val failure = request.httpFailure(status, error,
                        bookImagesRequired = rejectedImage && pageImages.isNotEmpty() && !allowBookTextFallback)
                    if (failure.bookImagesRequired) throw failure
                    if (singleRequest) throw failure
                    if (chatImages.isNotEmpty() && rejectedImage) throw failure
                    if (rejectedImage && textbookPdf == null && chatImages.isEmpty() && pageImages.isNotEmpty() && !visionFallbackTried) {
                        visionFallbackTried = true
                        requestPayload = payload(fullPrompt)
                        onRetry(0, 0)
                        continue
                    }
                    if (!failure.retryable || attempt >= MAX_RETRIES) throw failure
                    attempt++
                    val delay = RetryPolicy.delayMillis(attempt, failure.retryAfter)
                    request.disconnect()
                    onRetry(attempt, delay)
                    cancellableDelay(delay)
                    continue
                }
                val response = runCatching { JSONObject(body) }.getOrElse {
                    throw RemoteAiResponseException("AI API вернул некорректный ответ.")
                }
                response.optJSONObject("error")?.let { error ->
                    val code = error.optInt("code")
                    if (code in 400..599) throw request.httpFailure(code, error)
                    throw RemoteAiResponseException(RemoteAiFailure.PROVIDER_ERROR)
                }
                val choices = response.optJSONArray("choices") ?: throw RemoteAiResponseException("AI API вернул пустой ответ.")
                val choice = choices.optJSONObject(0)
                val message = choice?.optJSONObject("message")
                val answer = message.contentText().trim()
                if (cancelled.get()) throw CancellationException()
                if (answer.isNotBlank()) {
                    streamed = true
                    onPartial(answer)
                }
                checkRemoteFinish(choice?.opt("finish_reason") as? String, message.hasToolCall(), answer)
                if (answer.isBlank()) throw RemoteAiResponseException(RemoteAiFailure.EMPTY)
                return answer
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: RemoteAiHttpException) {
                throw error
            } catch (error: RemoteAiResponseException) {
                if (singleRequest || streamed || attempt >= MAX_RETRIES) throw error
                if (cancelled.get()) throw CancellationException()
                request?.disconnect()
                attempt++
                val delay = RetryPolicy.delayMillis(attempt, null)
                onRetry(attempt, delay)
                cancellableDelay(delay)
            } catch (error: IOException) {
                if (singleRequest || streamed || attempt >= MAX_RETRIES) throw error
                if (cancelled.get()) throw CancellationException()
                request?.disconnect()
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

internal data class RemoteTextbookPdf(val name: String, val bytes: ByteArray)

internal fun supportsFullTextbook(endpoint: String): Boolean = runCatching {
    val uri = java.net.URI(endpoint)
    uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null && uri.port in listOf(-1, 443) &&
        uri.host.equals("openrouter.ai", ignoreCase = true)
}.getOrDefault(false)

internal data class RemoteBookPageImage(val title: String, val pageNumber: Int, val jpegBytes: ByteArray)

private fun HttpURLConnection.httpFailure(
    status: Int, error: JSONObject?, bookImagesRequired: Boolean = false,
): RemoteAiHttpException {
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
        bookImagesRequired = bookImagesRequired,
    )
}

internal fun rejectsRemoteMedia(status: Int, message: String): Boolean =
    status in setOf(400, 415, 422) || (status == 404 &&
        listOf("image input", "vision input", "file input", "pdf input", "image modality").any { message.contains(it, ignoreCase = true) })

internal class RemoteAiHttpException(
    val status: Int,
    message: String,
    val retryAfter: String? = null,
    val rateLimitReset: String? = null,
    val limitSource: String = "",
    val errorCode: String = "",
    val providerMessage: String = "",
    val bookImagesRequired: Boolean = false,
) : IOException(message) {
    val retryable = status == 408 || status == 409 || status == 425 || status == 429 || status in 500..599
}

internal enum class RemoteAiFailure {
    LENGTH, INCOMPLETE_STREAM, INVALID_RESPONSE, TOOL_CALL, FILTERED, PROVIDER_ERROR, EMPTY, TOO_LARGE
}

internal class RemoteAiResponseException(
    message: String,
    val failure: RemoteAiFailure = RemoteAiFailure.INVALID_RESPONSE,
    val partial: String = "",
) : IOException(message) {
    constructor(failure: RemoteAiFailure, partial: String = "") : this(failure.name, failure, partial)
    val truncated: Boolean get() = failure == RemoteAiFailure.LENGTH
}

private fun JSONObject?.contentText(): String = when (val content = this?.opt("content")) {
    is String -> content
    is JSONArray -> buildString {
        for (i in 0 until content.length()) append(content.optJSONObject(i)?.opt("text") as? String ?: "")
    }
    else -> ""
}

private fun JSONObject?.hasToolCall(): Boolean = this != null &&
    ((optJSONArray("tool_calls")?.length() ?: 0) > 0 || optJSONObject("function_call") != null)

private fun checkRemoteFinish(reason: String?, hasToolCall: Boolean, answer: String) {
    val failure = when (reason?.lowercase(java.util.Locale.ROOT)) {
        "length", "max_tokens", "max_output_tokens" -> RemoteAiFailure.LENGTH
        "tool_calls", "function_call" -> RemoteAiFailure.TOOL_CALL
        "content_filter", "safety" -> RemoteAiFailure.FILTERED
        "error", "cancelled", "canceled" -> RemoteAiFailure.PROVIDER_ERROR
        null, "", "stop", "end_turn", "stop_sequence", "eos", "eos_token" ->
            if (hasToolCall) RemoteAiFailure.TOOL_CALL else null
        else -> RemoteAiFailure.INCOMPLETE_STREAM
    }
    if (failure != null) throw RemoteAiResponseException(failure, answer)
}

internal object RemoteAiStream {
    fun read(input: BufferedReader, cancelled: AtomicBoolean, onPartial: (String) -> Unit): String {
        val output = StringBuilder()
        val event = StringBuilder()
        var reason: String? = null
        var done = false
        var hasToolCall = false
        var received = 0
        fun dispatch() {
            if (event.isEmpty()) return
            val data = event.toString()
            event.setLength(0)
            if (data.trim() == "[DONE]") {
                done = true
                return
            }
            val payload = try { JSONObject(data) }
            catch (_: org.json.JSONException) {
                throw RemoteAiResponseException(RemoteAiFailure.INVALID_RESPONSE, output.toString())
            }
            if (payload.optJSONObject("error") != null)
                throw RemoteAiResponseException(RemoteAiFailure.PROVIDER_ERROR, output.toString())
            val choice = payload.optJSONArray("choices")?.optJSONObject(0) ?: return
            val delta = choice.optJSONObject("delta")
            hasToolCall = hasToolCall || delta.hasToolCall()
            val fragment = delta.contentText()
            if (fragment.isNotEmpty()) {
                output.append(fragment)
                onPartial(output.toString())
            }
            (choice.opt("finish_reason") as? String)?.takeIf(String::isNotEmpty)?.let { reason = it }
        }
        while (!done && reason == null) {
            if (cancelled.get()) throw CancellationException()
            val line = input.readBoundedLine()?.trimEnd('\r') ?: break
            received += line.length + 1
            if (received > MAX_RESPONSE_CHARS)
                throw RemoteAiResponseException(RemoteAiFailure.TOO_LARGE, output.toString())
            if (line.isEmpty()) dispatch()
            else if (line.startsWith("data:") || line == "data") {
                if (event.isNotEmpty()) event.append('\n')
                event.append(line.removePrefix("data").removePrefix(":").removePrefix(" "))
            }
        }
        if (cancelled.get()) throw CancellationException()
        dispatch()
        val answer = output.toString().trim()
        checkRemoteFinish(reason, hasToolCall, answer)
        if (!done && reason == null) throw RemoteAiResponseException(RemoteAiFailure.INCOMPLETE_STREAM, answer)
        if (answer.isBlank()) throw RemoteAiResponseException(RemoteAiFailure.EMPTY)
        return answer
    }
}

private fun BufferedReader.readBounded(): String {
    val output = StringBuilder()
    val buffer = CharArray(4096)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toString()
        if (output.length + count > MAX_RESPONSE_CHARS) throw RemoteAiResponseException("AI response exceeded the size limit.")
        output.append(buffer, 0, count)
    }
}

private fun BufferedReader.readBoundedLine(): String? {
    // BufferedReader.readLine would allocate unbounded memory before seeing a newline.
    val line = StringBuilder()
    while (true) {
        val value = read()
        if (value < 0) return if (line.isEmpty()) null else line.toString()
        if (value == '\n'.code) return line.toString()
        if (line.length >= MAX_RESPONSE_CHARS) throw RemoteAiResponseException("AI stream line exceeded the size limit.")
        line.append(value.toChar())
    }
}

internal fun configureOpenRouterOcr(endpoint: String, payload: JSONObject) {
    if (URL(endpoint).host.equals("openrouter.ai", ignoreCase = true)) {
        payload.put("reasoning", JSONObject().put("enabled", false))
    }
}

internal object RetryPolicy {
    fun delayMillis(attempt: Int, retryAfter: String?): Long {
        val headerMillis = retryAfter?.trim()?.toLongOrNull()?.coerceIn(0L, 60L)?.times(1000L)
        return (headerMillis ?: (1000L shl (attempt - 1).coerceIn(0, 6))).coerceIn(1000L, 60_000L)
    }
}

private const val MAX_BOOK_IMAGES = NotesRetriever.MAX_SOURCES
private const val MAX_CHAT_IMAGES = 4
internal const val MAX_RETRIES = 2
private const val MAX_RESPONSE_CHARS = 512 * 1024
private val STREAMING_HOSTS = setOf("api.openai.com", "openrouter.ai")

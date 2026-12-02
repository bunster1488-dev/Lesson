package app.lesson.ai

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Persistable document references selected through ACTION_OPEN_DOCUMENT. */
internal data class AiChatAttachment(val uri: String, val name: String, val mimeType: String)

internal data class RemoteChatImage(val name: String, val mimeType: String, val jpegBytes: ByteArray)

internal data class OpenRouterModelInfo(val id: String, val name: String, val acceptsImages: Boolean)

/** Model capability lookup uses OpenRouter's own public model catalog, not intermediary metadata. */
internal object OpenRouterModelCatalog {
    internal fun acceptsImageInput(modalities: Collection<String>): Boolean = modalities.any { it.equals("image", ignoreCase = true) }

    fun find(modelInput: String): OpenRouterModelInfo? {
        val modelId = modelInput.trim().removeSuffix(":free")
        if (modelId.isBlank() || modelId == "openrouter/free" || modelId == "auto") return null
        val query = URLEncoder.encode(modelId, Charsets.UTF_8.name())
        val connection = (URL("https://openrouter.ai/api/v1/models?q=$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val data = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                .optJSONArray("data") ?: return null
            (0 until data.length()).asSequence().mapNotNull { data.optJSONObject(it) }
                .firstOrNull { it.optString("id").equals(modelId, ignoreCase = true) }
                ?.let { model ->
                    val modalities = model.optJSONObject("architecture")?.optJSONArray("input_modalities")
                    val imageInput = modalities != null && acceptsImageInput(List(modalities.length()) { modalities.optString(it) })
                    OpenRouterModelInfo(model.optString("id", modelId), model.optString("name", modelId), imageInput)
                }
        } finally {
            connection.disconnect()
        }
    }
}

internal data class ApiChatModel(
    val id: String,
    val name: String,
    val free: Boolean?,
    val vision: Boolean?,
)

internal object ApiChatModelCatalog {
    fun list(config: RemoteAiConfig): List<ApiChatModel> {
        val base = config.endpoint.trimEnd('/').removeSuffix("/chat/completions")
        val uri = java.net.URI(base)
        require(uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null)
        val path = if (uri.host.equals("openrouter.ai", true)) "/models/user" else "/models"
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        }
        return try {
            check(connection.responseCode in 200..299)
            val buffer = CharArray(8192)
            val response = StringBuilder()
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    check(response.length + count <= 5_000_000)
                    response.append(buffer, 0, count)
                }
            }
            parse(JSONObject(response.toString()))
        } finally {
            connection.disconnect()
        }
    }

    internal fun parse(body: JSONObject): List<ApiChatModel> {
        val data = body.getJSONArray("data")
        return (0 until data.length()).asSequence().mapNotNull { index ->
            val entry = data.optJSONObject(index) ?: return@mapNotNull null
            val id = entry.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val pricing = entry.optJSONObject("pricing")
            val prices = pricing?.keys()?.asSequence()?.filterNot { it == "discount" }
                ?.map { pricing.optString(it) }?.toList().orEmpty()
            val free = freeTier(id, prices)
            val modalities = entry.optJSONObject("architecture")?.optJSONArray("input_modalities")
                ?: entry.optJSONArray("input_modalities")
            val vision = modalities?.let { OpenRouterModelCatalog.acceptsImageInput(List(it.length()) { i -> it.optString(i) }) }
            ApiChatModel(id, entry.optString("name", id), free, vision)
        }.toList().let(::order)
    }

    internal fun order(models: List<ApiChatModel>): List<ApiChatModel> =
        models.distinctBy { it.id }.sortedWith(compareBy<ApiChatModel> {
            when (it.free) { true -> 0; false -> 1; null -> 2 }
        }.thenBy { it.name.lowercase(java.util.Locale.ROOT) })

    internal fun freeTier(id: String, prices: List<String>): Boolean? {
        if (id.endsWith(":free") || id == "openrouter/free") return true
        val values = prices.map(String::toBigDecimalOrNull)
        return when {
            values.any { it != null && it.signum() > 0 } -> false
            values.isEmpty() || values.any { it == null || it.signum() < 0 } -> null
            else -> true
        }
    }
}

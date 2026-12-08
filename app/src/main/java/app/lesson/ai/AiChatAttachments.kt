package app.lesson.ai

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Persistable document references selected through ACTION_OPEN_DOCUMENT. */
internal data class AiChatAttachment(
    val uri: String, val name: String, val mimeType: String, val pdfPage: Int? = null, val sourceId: String? = null,
)

/** A sent photo can authorize just its own request to the selected model. */
internal fun List<AiChatAttachment>.isDirectPhotoMessage(): Boolean =
    isNotEmpty() && all { it.pdfPage == null && it.sourceId == null && it.mimeType.startsWith("image/", ignoreCase = true) }


internal data class RemoteChatImage(val name: String, val mimeType: String, val jpegBytes: ByteArray, val sourceId: String? = null)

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

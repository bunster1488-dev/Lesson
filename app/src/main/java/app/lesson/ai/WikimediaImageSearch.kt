package app.lesson.ai

import android.text.Html
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal data class CommonsImage(
    val title: String,
    val imageBytes: ByteArray,
    val descriptionUrl: String,
    val author: String,
    val license: String
)

/** Small, attribution-preserving image search using Wikimedia Commons' public Action API. */
internal object WikimediaImageSearch {
    fun search(query: String): List<CommonsImage> {
        val clean = query.trim().take(120)
        if (clean.length < 2) return emptyList()
        val encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8.name())
        val endpoint = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrnamespace=6&gsrlimit=4&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=640&format=json"
        val root = JSONObject(request(endpoint, 1_000_000).toString(Charsets.UTF_8))
        val pages = root.optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val result = mutableListOf<CommonsImage>()
        val keys = pages.keys()
        while (keys.hasNext() && result.size < 4) {
            val page = pages.optJSONObject(keys.next()) ?: continue
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val thumb = info.optString("thumburl")
            val description = info.optString("descriptionurl")
            if (!thumb.startsWith("https://upload.wikimedia.org/") ||
                !description.startsWith("https://commons.wikimedia.org/")) continue
            val metadata = info.optJSONObject("extmetadata")
            val license = plain(metadata?.optJSONObject("LicenseShortName")?.optString("value").orEmpty())
            if (license.isBlank()) continue
            val author = plain(metadata?.optJSONObject("Artist")?.optString("value").orEmpty())
                .ifBlank { plain(metadata?.optJSONObject("Credit")?.optString("value").orEmpty()) }
            val image = runCatching { request(thumb, 2_000_000) }.getOrNull() ?: continue
            result += CommonsImage(page.optString("title").removePrefix("File:"), image, description, author, license)
        }
        return result
    }

    private fun request(address: String, maximumBytes: Int): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("User-Agent", "LessonAndroid/0.1 (educational image search; contact via Wikimedia Commons file page)")
        return try {
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= maximumBytes) { "Wikimedia response too large" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    @Suppress("DEPRECATION")
    private fun plain(value: String): String = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY)
        .toString().replace(Regex("\\s+"), " ").trim().take(240)
}

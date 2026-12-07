package app.lesson.ai

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

internal object LessonWebSearch {
    private const val LIMIT = 2
    private const val MAX_RESPONSE = 128_000

    private val explicitSearch = Regex(
        """(?iu)\b(?:в интернете|в сети|онлайн|in the web|on the web|on the internet|online|pe internet)\b""",
    )

    fun explicitlyRequested(question: String): Boolean = explicitSearch.containsMatchIn(question)

    fun search(context: Context, question: String, language: String): List<StudySnippet> {
        val query = question.trim().take(400)
        val locale = language.takeIf { it in setOf("ru", "ro", "en") } ?: "en"
        val key = RemoteAiConfigStore.loadSearchKey(context)
        if (key != null) {
            val request = JSONObject().put("query", query).put("language", locale)
                .put("search_depth", "basic").put("auto_parameters", false).put("max_results", LIMIT)
                .put("include_answer", false).put("include_raw_content", false).put("safe_search", true)
            return parseTavily(request("https://api.tavily.com/search", request, key))
        }
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val host = "$locale.wikipedia.org"
        val address = "https://$host/w/api.php?action=query&generator=search&gsrsearch=$encoded" +
            "&gsrnamespace=0&gsrlimit=$LIMIT&prop=extracts&exintro=1&explaintext=1&exlimit=max&exchars=500&format=json&formatversion=2"
        val response = request(address)
        val pages = response.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        return (0 until pages.length()).mapNotNull(pages::optJSONObject)
            .sortedBy { it.optInt("index", Int.MAX_VALUE) }.mapNotNull { page ->
                val id = page.optLong("pageid")
                if (id <= 0) return@mapNotNull null
                snippet(page.optString("title"), page.optString("extract"), "https://$host/?curid=$id")
            }.take(LIMIT)
    }

    internal fun parseTavily(response: JSONObject): List<StudySnippet> {
        val rows = response.getJSONArray("results")
        return (0 until rows.length()).asSequence().mapNotNull(rows::optJSONObject)
            .mapNotNull { snippet(it.optString("title"), it.optString("content"), it.optString("url")) }
            .distinctBy { it.url }.take(LIMIT).toList()
    }

    private fun snippet(title: String, text: String, url: String): StudySnippet? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null ||
            title.isBlank() || text.isBlank() || url.length > 250) return null
        return StudySnippet(0, title.trim().take(90), text.trim().take(350), url = url)
    }

    private fun request(address: String, body: JSONObject? = null, key: String? = null): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 12_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "LessonAndroid/1.0 (educational search; https://github.com/bunster1488-dev/Lesson)")
        }
        try {
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $key")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            if (connection.responseCode !in 200..299) throw IOException("Web search HTTP ${connection.responseCode}")
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    if (output.size() + count > MAX_RESPONSE) throw IOException("Web search response too large")
                    output.write(chunk, 0, count)
                }
                output.toByteArray()
            }
            return JSONObject(bytes.toString(Charsets.UTF_8)).also {
                if (it.has("error")) throw IOException("Web search API error")
            }
        } finally { connection.disconnect() }
    }
}

package app.lesson.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Html
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

internal data class ChatImageAttachment(
    val imageId: Long,
    val thumbnailUrl: String,
    val originalUrl: String?,
    val sourcePageUrl: String,
    val altText: String,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val creator: String,
    val license: String,
) {
    val sourceName get() = "Wikimedia Commons"

    init {
        require(imageId > 0 && width > 0 && height > 0)
        require(LessonImageSearch.thumbnailHost(thumbnailUrl) != null)
        require(originalUrl == null || LessonImageSearch.allowed(originalUrl, "upload.wikimedia.org"))
        require(LessonImageSearch.allowed(sourcePageUrl, "commons.wikimedia.org"))
        require(mimeType in LessonImageSearch.raster)
        require(altText.length in 1..200 && creator.length <= 180 && license.length in 1..80)
    }

    fun json(): JSONObject = JSONObject().put("imageId", imageId).put("thumbnailUrl", thumbnailUrl)
        .put("originalUrl", originalUrl).put("sourcePageUrl", sourcePageUrl).put("altText", altText)
        .put("width", width).put("height", height).put("mimeType", mimeType).put("creator", creator).put("license", license)

    companion object {
        fun read(data: JSONObject): ChatImageAttachment = ChatImageAttachment(
            data.getLong("imageId"), data.getString("thumbnailUrl"),
            (data.opt("originalUrl") as? String)?.takeUnless(String::isBlank),
            data.getString("sourcePageUrl"), data.getString("altText"), data.getInt("width"), data.getInt("height"),
            data.getString("mimeType"), data.getString("creator"), data.getString("license"),
        )
    }
}

internal object LessonImageSearch {
    val raster = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
    private const val MAX_DOWNLOAD = 12 * 1024 * 1024
    private const val MAX_PREVIEW = 1024 * 1024
    private const val AGENT = "Lesson/8.102 (Android study app; https://github.com/bunster1488-dev/Lesson)"
    private val previews = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val request = Regex("""(?iu)^(?:найди|покажи|подбери|find|show(?: me)?|search for|găsește|arată(?:-mi)?)\s+(?:(?:в интернете|мне|me|online|niște)\s+)?(?:(?:фото(?:графи[июя])?|картинк[иу]|изображени[ея]|иллюстраци[июи]|(?:an? |some )?(?:images?|pictures?|photos?|illustrations?)|(?:o |câteva )?(?:fotografi[ei]|poze|imagini|imagine)))\s*(?:of\s+|with\s+|cu\s+)?(.*)""")

    fun queryFor(question: String): String? = request.matchEntire(question.trim().trimEnd('.', '?', '!'))
        ?.groupValues?.get(1)?.trim()?.take(180)?.takeIf { it.length >= 2 }

    fun allowed(value: String, host: String): Boolean = runCatching {
        val uri = URI(value)
        value.length <= 2_048 && uri.scheme == "https" && uri.host.equals(host, true) &&
            uri.rawUserInfo == null && uri.port == -1 && uri.rawPath.orEmpty().startsWith("/") &&
            uri.rawPath.orEmpty().length > 1
    }.getOrDefault(false)

    internal fun thumbnailHost(url: String): String? = when {
        allowed(url, "thumb.wikimedia.org") -> "thumb.wikimedia.org"
        allowed(url, "upload.wikimedia.org") -> "upload.wikimedia.org"
        else -> null
    }

    suspend fun search(query: String): List<ChatImageAttachment> = withContext(Dispatchers.IO) {
        val term = URLEncoder.encode(query.take(180), Charsets.UTF_8.name())
        val endpoint = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2" +
            "&generator=search&gsrnamespace=6&gsrlimit=8&gsrsearch=$term" +
            "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth=320" +
            "&iiextmetadatafilter=LicenseShortName%7CArtist%7CAttributionRequired"
        val bytes = download(endpoint, "commons.wikimedia.org", MAX_PREVIEW, setOf("application/json"))
        parse(JSONObject(bytes.toString(Charsets.UTF_8)))
    }

    fun parse(response: JSONObject): List<ChatImageAttachment> {
        require(!response.has("error"))
        val pages = response.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        return (0 until minOf(12, pages.length())).mapNotNull { pages.optJSONObject(it) }
            .sortedBy { it.optInt("index", Int.MAX_VALUE) }.mapNotNull { page ->
                runCatching {
                    val info = page.getJSONArray("imageinfo").getJSONObject(0)
                    val meta = info.getJSONObject("extmetadata")
                    fun text(name: String, max: Int) = Html.fromHtml(
                        meta.optJSONObject(name)?.optString("value")?.take(4_000).orEmpty(), Html.FROM_HTML_MODE_LEGACY,
                    ).toString().trim().take(max)
                    val license = text("LicenseShortName", 80)
                    require(license.uppercase() == "PUBLIC DOMAIN" || license.uppercase().startsWith("CC0") ||
                        Regex("""(?i)CC BY(?:-SA)? [1-4]\.\d(?: [A-Za-z -]+)?""").matches(license))
                    val rights = text("Artist", 180)
                    require(!license.startsWith("CC BY", true) || rights.isNotBlank())
                    ChatImageAttachment(page.getLong("pageid"), info.getString("thumburl"),
                        info.optString("url").takeIf { allowed(it, "upload.wikimedia.org") },
                        info.getString("descriptionurl"), page.getString("title").removePrefix("File:").take(200),
                        info.getInt("width"), info.getInt("height"), info.getString("mime"), rights, license)
                }.getOrNull()
            }.distinctBy { it.imageId }.take(4)
    }

    fun modelSources(results: List<ChatImageAttachment>): List<AiSourceMaterial> =
        results.take(AiContextEngine.MAX_SELECTED).mapIndexed { index, image ->
            val ref = AiSourceRef(AiSourceKind.WEB, "commons-image-${image.imageId}", "Wikimedia Commons · ${index + 1}")
            AiSourceMaterial(ref, "File title: ${image.altText}\nLicense: ${image.license}")
        }

    suspend fun bitmap(url: String, preview: Boolean): Bitmap = withContext(Dispatchers.IO) {
        if (preview) previews.get(url)?.let { return@withContext it }
        val host = if (preview) requireNotNull(thumbnailHost(url)) else "upload.wikimedia.org"
        val bytes = download(url, host, if (preview) MAX_PREVIEW else MAX_DOWNLOAD, raster)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..20_000 && bounds.outHeight in 1..20_000 && bounds.outMimeType in raster)
        var sample = 1
        val maximum = if (preview) 420 else 2048
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maximum) sample *= 2
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }))
        if (preview) previews.put(url, bitmap)
        bitmap
    }

    suspend fun saveOriginal(item: ChatImageAttachment, resolver: android.content.ContentResolver, uri: android.net.Uri) =
        withContext(Dispatchers.IO) {
            val url = requireNotNull(item.originalUrl)
            val bytes = download(url, "upload.wikimedia.org", MAX_DOWNLOAD, setOf(item.mimeType))
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outMimeType == item.mimeType)
            requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
        }

    private fun download(url: String, host: String, limit: Int, types: Set<String>): ByteArray {
        require(allowed(url, host))
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 7_000
            connection.setRequestProperty("User-Agent", AGENT)
            require(connection.responseCode == 200)
            require(connection.contentLengthLong <= limit)
            require(connection.contentType?.substringBefore(';')?.trim()?.lowercase() in types)
            return connection.inputStream.use { source ->
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    require(bytes.size() + count <= limit)
                    bytes.write(buffer, 0, count)
                }
                bytes.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}

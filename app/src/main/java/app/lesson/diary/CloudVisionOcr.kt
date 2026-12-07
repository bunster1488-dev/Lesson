package app.lesson.diary

import android.content.Context
import android.graphics.Bitmap
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.time.YearMonth
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Cloud Vision handwritten document OCR. The key stays encrypted by Android Keystore. */
object CloudVisionOcr {
    private const val PREFS = "cloud_vision_ocr"
    private const val KEY_ALIAS = "lesson.cloud_vision_ocr.aes"
    private const val MAX_RESPONSE_CHARS = 8 * 1024 * 1024
    const val MONTHLY_LOCAL_LIMIT = 900

    fun hasKey(context: Context): Boolean = prefs(context).contains("key")

    fun saveKey(context: Context, raw: String) {
        val key = raw.trim()
        require(key.length in 20..512) { "Invalid API key" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.iv + cipher.doFinal(key.toByteArray(Charsets.UTF_8))
        prefs(context).edit().putString("key", Base64.encodeToString(encrypted, Base64.NO_WRAP)).apply()
    }

    fun clearKey(context: Context) {
        prefs(context).edit().remove("key").apply()
    }

    internal suspend fun recognize(context: Context, bitmap: Bitmap, diaryTable: Boolean = false): DiaryOcrResult = withContext(Dispatchers.IO) {
        val apiKey = decryptKey(context) ?: error("Сначала сохраните ключ Cloud Vision в настройках сканирования.")
        reserveMonthlyUnit(context)
        val started = System.currentTimeMillis()
        val imageBytes = java.io.ByteArrayOutputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 91, out)) { "Не удалось подготовить снимок." }
            out.toByteArray()
        }
        require(imageBytes.size <= 8 * 1024 * 1024) { "Снимок слишком большой для облачного распознавания." }
        val image = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
        val payload = JSONObject().put("requests", JSONArray().put(
            JSONObject()
                .put("image", JSONObject().put("content", image))
                .put("features", JSONArray().put(JSONObject().put("type", "DOCUMENT_TEXT_DETECTION")))
                .put("imageContext", JSONObject().put("languageHints", JSONArray().put("ru").apply { if (diaryTable) put("ro") }))
        )).toString()
        val address = "https://vision.googleapis.com/v1/images:annotate"
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("x-goog-api-key", apiKey)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readVisionResponse() }.orEmpty()
            val root = runCatching { JSONObject(responseText) }.getOrElse { JSONObject() }
            if (status !in 200..299) {
                val message = root.optJSONObject("error")?.optString("message").orEmpty()
                throw IOException("Cloud Vision ($status): ${message.ifBlank { "проверьте подключение и ключ API" }.take(180)}")
            }
            val first = root.optJSONArray("responses")?.optJSONObject(0) ?: error("Cloud Vision вернул пустой ответ.")
            first.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let { throw IOException("Cloud Vision: ${it.take(180)}") }
            val annotation = first.optJSONObject("fullTextAnnotation") ?: throw VisionImageException(VisionImageIssue.NO_TEXT)
            val recognized = annotation.optString("text").trim()
            if (recognized.isBlank()) throw VisionImageException(VisionImageIssue.NO_TEXT)
            val confidences = mutableListOf<Double>()
            val cells = mutableListOf<OcrCandidate>()
            val pages = annotation.optJSONArray("pages")
            for (pageIndex in 0 until (pages?.length() ?: 0)) {
                val blocks = pages!!.optJSONObject(pageIndex)?.optJSONArray("blocks")
                for (blockIndex in 0 until (blocks?.length() ?: 0)) {
                    val paragraphs = blocks!!.optJSONObject(blockIndex)?.optJSONArray("paragraphs")
                    for (paragraphIndex in 0 until (paragraphs?.length() ?: 0)) {
                        val paragraph = paragraphs!!.optJSONObject(paragraphIndex) ?: continue
                        val confidence = paragraph.optDouble("confidence", -1.0)
                        if (confidence in 0.0..1.0) confidences += confidence
                        if (diaryTable) cells += paragraphCells(paragraph)
                    }
                }
            }
            val confidence = confidences.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: .5f
            DiaryOcrResult(
                cyrillic = cells.ifEmpty { listOf(OcrCandidate(recognized, confidence)) },
                latin = emptyList(),
                elapsedMs = System.currentTimeMillis() - started,
                source = "Google Cloud Vision · DOCUMENT_TEXT_DETECTION"
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun Reader.readVisionResponse(): String = buildString {
        val buffer = CharArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (length + count > MAX_RESPONSE_CHARS) throw IOException("Ответ Cloud Vision слишком большой.")
            append(buffer, 0, count)
        }
    }

    private fun paragraphCells(paragraph: JSONObject): List<OcrCandidate> {
        val words = paragraph.optJSONArray("words") ?: return emptyList()
        val cells = mutableListOf<OcrCandidate>()
        val line = mutableListOf<OcrCandidate>()
        fun flush() {
            if (line.isEmpty()) return
            val boxes = line.mapNotNull { it.box }
            cells += OcrCandidate(line.joinToString(" ") { it.text }, line.minOf { it.confidence }, DiaryBox(
                boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom },
            ))
            line.clear()
        }
        for (index in 0 until words.length()) {
            val word = words.optJSONObject(index) ?: continue
            val vertices = word.optJSONObject("boundingBox")?.optJSONArray("vertices") ?: continue
            val points = (0 until vertices.length()).mapNotNull { vertices.optJSONObject(it) }
            if (points.size != 4) continue
            val box = DiaryBox(points.minOf { it.optInt("x").toFloat() }, points.minOf { it.optInt("y").toFloat() },
                points.maxOf { it.optInt("x").toFloat() }, points.maxOf { it.optInt("y").toFloat() })
            val symbols = word.optJSONArray("symbols") ?: continue
            val text = (0 until symbols.length()).joinToString("") { symbols.optJSONObject(it)?.optString("text").orEmpty() }
            if (text.isBlank()) continue
            val last = line.lastOrNull()?.box
            if (last != null && (box.vertical != last.vertical ||
                    if (box.vertical) kotlin.math.abs(box.x - last.x) > (box.right - box.left) * .65f ||
                        box.top - last.bottom > (box.right - box.left) * .75f
                    else kotlin.math.abs(box.y - last.y) > box.height * .65f ||
                        box.left - last.right > box.height * .75f)
            ) flush()
            val confidence = word.optDouble("confidence", paragraph.optDouble("confidence", .5)).toFloat().coerceIn(0f, 1f)
            line += OcrCandidate(text, confidence, box)
            val end = symbols.optJSONObject(symbols.length() - 1)?.optJSONObject("property")
                ?.optJSONObject("detectedBreak")?.optString("type")
            if (end == "EOL_SURE_SPACE" || end == "LINE_BREAK") flush()
        }
        flush()
        return cells
    }

    fun monthlyUsage(context: Context): Int {
        val prefs = prefs(context)
        val month = YearMonth.now().toString()
        return if (prefs.getString("month", null) == month) prefs.getInt("count", 0) else 0
    }

    @Synchronized
    private fun reserveMonthlyUnit(context: Context) {
        val prefs = prefs(context)
        val month = YearMonth.now().toString()
        val count = if (prefs.getString("month", null) == month) prefs.getInt("count", 0) else 0
        check(count < MONTHLY_LOCAL_LIMIT) {
            "Достигнут локальный лимит $MONTHLY_LOCAL_LIMIT облачных сканов за месяц. Так приложение не превысит бесплатную квоту при использовании этого ключа только здесь."
        }
        check(prefs.edit().putString("month", month).putInt("count", count + 1).commit()) {
            "Не удалось сохранить счётчик бесплатных облачных запросов."
        }
    }

    internal fun decryptKey(context: Context): String? {
        val raw = prefs(context).getString("key", null) ?: return null
        val bytes = Base64.decode(raw, Base64.NO_WRAP)
        require(bytes.size > 12) { "Сохранённый ключ повреждён. Сохраните его ещё раз." }
        val iv = bytes.copyOfRange(0, 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

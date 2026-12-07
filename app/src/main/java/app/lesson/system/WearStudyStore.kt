package app.lesson.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Base64
import app.lesson.ai.MathImageMedia
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** Keeps phone edits private until the user explicitly updates the band shelf. */
internal class WearStudyStore(
    context: Context,
    private val requestTransfer: (Context) -> Unit = { WearBridgeProvider.refreshStudy(it) },
) {
    private val app = context.applicationContext
    private val file = AtomicFile(File(app.noBackupFilesDir, "lesson-wear-study-v1.json"))

    data class Item(val id: String, val title: String, val text: String, val image: String?)
    data class Shelf(
        val items: List<Item>, val hasPublishedItems: Boolean, val hasChanges: Boolean,
        val delivery: Delivery, val confirmedAt: Long?,
    )
    data class TextImport(val title: String, val text: String)

    enum class Result { SAVED, QUEUED, INVALID, FULL, TOO_LARGE, SHARING_OFF, ERROR }
    enum class Delivery { NONE, QUEUED, DELIVERED }

    data class BandNote(
        val id: String, val title: String, val text: String, val revision: String,
        val createdAt: Long, val updatedAt: Long,
    )
    private data class NoteTimes(val createdAt: Long, val updatedAt: Long, val mutation: String = "")
    private data class State(
        val drafts: List<Item> = emptyList(), val published: List<Item> = emptyList(), val publishedOnce: Boolean = false,
        val noteTimes: Map<String, NoteTimes> = emptyMap(),
    )

    fun shelf(): Shelf {
        val state = synchronized(lock) { read() }
        val digest = state.published.takeIf { state.publishedOnce }
            ?.let { WearScheduleWire.checksum(encode(it).toString()) }
        val status = if (digest != null) WearBridgeProvider.companionStatus(app) else null
        val confirmedAt = status?.getLong("study-confirmed-at")?.takeIf {
            it > 0 && status.getString("study-confirmed-digest") == digest
        }
        val delivery = when {
            digest == null -> Delivery.NONE
            confirmedAt != null -> Delivery.DELIVERED
            else -> Delivery.QUEUED
        }
        return Shelf(state.drafts, state.published.isNotEmpty(), state.drafts != state.published, delivery, confirmedAt)
    }

    fun snapshot(): JSONArray = synchronized(lock) { encode(read().published) }
    fun outgoingBody(): String? = synchronized(lock) {
        val state = read()
        if (state.publishedOnce) encode(state.published).toString() else null
    }

    fun save(title: String, text: String, image: String? = null, id: String? = null): Result = attempt {
        updateDraft(title, text, image, id)
    }

    fun remove(id: String): Result = attempt {
        val state = read()
        val remaining = state.drafts.filterNot { it.id == id }
        if (remaining != state.drafts) write(state.copy(
            drafts = remaining, noteTimes = if (state.published.none { it.id == id }) state.noteTimes - id else state.noteTimes,
        ))
        Result.SAVED
    }

    fun bandNotes(): List<BandNote> = synchronized(lock) {
        val state = read()
        state.published.filter(::fitsBandNote).map { item -> item.bandNote(state.noteTimes[item.id]) }
    }

    fun applyBandNote(id: String, base: String, title: String?, text: String?, mutation: String): String =
        synchronized(lock) {
            runCatching {
                val state = read()
                val published = state.published.firstOrNull { it.id == id }
                val draft = state.drafts.firstOrNull { it.id == id }
                val previous = state.noteTimes[id]
                if (previous?.mutation == mutation) return@synchronized "OK"
                if (published == null && draft == null && title == null) return@synchronized "OK"
                if (published?.revision().orEmpty() != base || draft != published ||
                    (published != null && !fitsBandNote(published))) return@synchronized "CONFLICT"
                val item = if (title != null && text != null) Item(id, title, text, null) else null
                if (item != null && !fitsBandNote(item)) return@synchronized "INVALID"
                fun replace(items: List<Item>): List<Item> = when {
                    item == null -> items.filterNot { it.id == id }
                    published == null -> listOf(item) + items
                    else -> items.map { if (it.id == id) item else it }
                }
                val drafts = replace(state.drafts)
                val shared = replace(state.published)
                if (capacity(drafts) != null || capacity(shared) != null) return@synchronized "FULL"
                val now = System.currentTimeMillis()
                val times = if (item == null) state.noteTimes - id else
                    state.noteTimes + (id to NoteTimes(previous?.createdAt ?: now, now, mutation))
                write(state.copy(drafts = drafts, published = shared, publishedOnce = true, noteTimes = times))
                "OK"
            }.getOrDefault("ERROR")
        }

    private fun Item.revision(): String = MessageDigest.getInstance("SHA-256")
        .digest((title + "\u0000" + text).toByteArray(Charsets.UTF_8))
        .take(12).joinToString("") { "%02x".format(it) }

    private fun Item.bandNote(times: NoteTimes?) =
        BandNote(id, title, text, revision(), times?.createdAt ?: 0, times?.updatedAt ?: 0)

    private fun fitsBandNote(item: Item): Boolean = item.image == null &&
        validBandText(item.title, MAX_TITLE, 120) && validBandText(item.text, 120, 360)

    private fun validBandText(value: String, limit: Int, bytes: Int): Boolean =
        value.length in 1..limit && value.isNotBlank() && value.trim() == value &&
            value.toByteArray(Charsets.UTF_8).size <= bytes && value.none { it.code < 32 || it.code in 127..159 }

    fun sendBitmap(title: String, text: String, bitmap: Bitmap): Result = photoResult(bitmap) { image ->
        val id = UUID.randomUUID().toString()
        val saved = updateDraft(title, text, image, null, id)
        if (saved != Result.SAVED) return@photoResult saved
        if (!WearBridgeProvider.enabled(app)) return@photoResult Result.SHARING_OFF
        queueItem(id)
    }

    fun sendItem(id: String): Result = attempt {
        if (!WearBridgeProvider.enabled(app)) return@attempt Result.SHARING_OFF
        queueItem(id)
    }

    fun sendToBand(): Result = attempt {
        if (!WearBridgeProvider.enabled(app)) return@attempt Result.SHARING_OFF
        val state = read()
        queue(state.copy(published = state.drafts))
    }

    /** Uses the same bounded, orientation-aware Gallery import as the math image composer. */
    suspend fun photoFromUri(uri: Uri): String? {
        val bitmap = MathImageMedia.load(app, uri, pdfPage = null, maxPhotoSide = MAX_PHOTO_SIDE).bitmap
        return try {
            encodePhoto(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun textFromUri(uri: Uri): TextImport? {
        val resolver = app.contentResolver
        val text = resolver.openInputStream(uri)?.use { input ->
            val bytes = ByteArray(MAX_IMPORT_BYTES + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count < 0) break
                size += count
            }
            if (size > MAX_IMPORT_BYTES) return null
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, size)).toString()
                .removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
        } ?: return null
        if (text.isEmpty() || text.length > MAX_TEXT || unsupportedText.containsMatchIn(text)) return null
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        return TextImport(WearScheduleWire.shortText(name.substringBeforeLast('.'), MAX_TITLE), text)
    }

    private fun photoResult(bitmap: Bitmap, block: (String) -> Result): Result = try {
        val image = encodePhoto(bitmap)
        if (image == null) Result.TOO_LARGE else attempt { block(image) }
    } catch (_: Exception) {
        Result.ERROR
    }

    private fun attempt(block: () -> Result): Result = synchronized(lock) {
        try {
            block()
        } catch (_: Exception) {
            Result.ERROR
        }
    }

    private fun updateDraft(title: String, text: String, image: String?, editId: String?, newId: String? = null): Result {
        val shortTitle = WearScheduleWire.shortText(title, MAX_TITLE)
        val shortText = limitText(text.replace("\r\n", "\n").replace('\r', '\n')
            .replace(unsupportedText, " ").trim(), MAX_TEXT)
        if (shortTitle.isBlank() || (shortText.isBlank() && image == null) || !validPhoto(image)) return Result.INVALID
        val state = read()
        val item = Item(editId ?: newId ?: UUID.randomUUID().toString(), shortTitle, shortText, image)
        val updated = if (editId == null) {
            listOf(item) + state.drafts
        } else {
            if (state.drafts.none { it.id == editId }) return Result.INVALID
            state.drafts.map { if (it.id == editId) item else it }
        }
        capacity(updated)?.let { return it }
        val previous = state.noteTimes[item.id]
        val now = System.currentTimeMillis()
        write(state.copy(drafts = updated, noteTimes = state.noteTimes + (item.id to NoteTimes(previous?.createdAt ?: now, now))))
        return Result.SAVED
    }

    private fun queue(state: State): Result {
        val ids = (state.drafts + state.published).mapTo(mutableSetOf(), Item::id)
        write(state.copy(publishedOnce = true, noteTimes = state.noteTimes.filterKeys(ids::contains)))
        requestTransfer(app)
        // Saving the outgoing snapshot and scheduling transport are local; a band ACK is separate.
        return Result.QUEUED
    }

    private fun queueItem(id: String): Result {
        val state = read()
        val item = state.drafts.firstOrNull { it.id == id } ?: return Result.INVALID
        val outgoing = listOf(item) + state.published.filterNot { it.id == id }
        capacity(outgoing)?.let { return it }
        return queue(state.copy(published = outgoing))
    }

    private fun read(): State {
        val raw = try {
            file.openRead().bufferedReader().use { reader ->
                val chars = CharArray(MAX_FILE_CHARS + 1)
                var length = 0
                while (length < chars.size) {
                    val count = reader.read(chars, length, chars.size - length)
                    if (count < 0) break
                    length += count
                }
                check(length <= MAX_FILE_CHARS)
                String(chars, 0, length)
            }
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists()) throw error
            return State()
        }
        val document = JSONObject(raw)
        val published = decode(document.getJSONArray("published"))
        val drafts = decode(document.getJSONArray("drafts"))
        val times = document.optJSONObject("noteTimes")
        val metadata = (drafts + published).distinctBy(Item::id).mapNotNull { item ->
            times?.optJSONObject(item.id)?.let {
                item.id to NoteTimes(it.getLong("createdAt"), it.getLong("updatedAt"), it.optString("mutation"))
            }
        }.toMap()
        return State(drafts, published, document.optBoolean("publishedOnce", published.isNotEmpty()), metadata)
    }

    private fun write(state: State) {
        val bytes = JSONObject().put("drafts", encode(state.drafts)).put("published", encode(state.published))
            .put("publishedOnce", state.publishedOnce).put("noteTimes", JSONObject().apply {
                state.noteTimes.forEach { (id, times) ->
                    put(id, JSONObject().put("createdAt", times.createdAt).put("updatedAt", times.updatedAt).put("mutation", times.mutation))
                }
            }).toString().toByteArray(Charsets.UTF_8)
        val output = file.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
        file.finishWrite(output)
        check(file.openRead().use { it.readBytes() }.contentEquals(bytes))
    }

    private fun decode(array: JSONArray): List<Item> {
        check(array.length() <= MAX_ITEMS)
        val items = (0 until array.length()).map { index ->
            val entry = array.getJSONObject(index)
            val id = entry.getString("id")
            val title = entry.getString("title")
            val text = entry.getString("text")
            val image = if (entry.has("image")) entry.getString("image") else null
            check(uuid.matches(id) && title.isNotBlank() && title.length <= MAX_TITLE && text.length <= MAX_TEXT &&
                (text.isNotBlank() || image != null) && validPhoto(image))
            Item(id, title, text, image)
        }
        check(items.map(Item::id).distinct().size == items.size && capacity(items) == null)
        return items
    }

    private fun encode(items: List<Item>): JSONArray = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().put("id", item.id).put("title", item.title).put("text", item.text).apply {
                item.image?.let { put("image", it) }
            })
        }
    }

    private fun capacity(items: List<Item>): Result? = when {
        items.size > MAX_ITEMS -> Result.FULL
        encode(items).toString().length > MAX_SHELF_CHARS -> Result.TOO_LARGE
        else -> null
    }

    companion object {
        const val MAX_ITEMS = 5
        const val MAX_TITLE = 40
        const val MAX_TEXT = 400
        const val MAX_SHELF_CHARS = 20_000
        private const val MAX_PHOTO_BASE64 = 14_400
        private const val MAX_PHOTO_BYTES = MAX_PHOTO_BASE64 / 4 * 3
        private const val MAX_PHOTO_SIDE = 480
        private const val MAX_IMPORT_BYTES = MAX_TEXT * 4 + 3
        private const val MAX_FILE_CHARS = MAX_SHELF_CHARS * 2 + 2048
        private val lock = Any()
        private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val base64 = Regex("[A-Za-z0-9+/]+={0,2}")
        private val unsupportedText = Regex("[\\p{Cc}\\p{Cf}\\p{Cs}&&[^\\n\\t]]")

        fun limitText(text: String, limit: Int): String = text.take(limit)
            .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }

        fun photoPreview(image: String): Bitmap? {
            val bytes = photoBytes(image) ?: return null
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }

        private fun validPhoto(image: String?): Boolean = image == null || photoBytes(image) != null

        private fun photoBytes(image: String): ByteArray? {
            if (image.length !in 8..MAX_PHOTO_BASE64 || image.length % 4 != 0 || !base64.matches(image)) return null
            val bytes = Base64.decode(image, Base64.DEFAULT)
            if (bytes.size < 4 || bytes[0].toInt() and 0xff != 0xff || bytes[1].toInt() and 0xff != 0xd8 ||
                bytes[bytes.lastIndex - 1].toInt() and 0xff != 0xff || bytes.last().toInt() and 0xff != 0xd9) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            return bytes.takeIf {
                options.outMimeType == "image/jpeg" && options.outWidth in 1..MAX_PHOTO_SIDE &&
                    options.outHeight in 1..MAX_PHOTO_SIDE
            }
        }

        internal fun encodePhoto(source: Bitmap): String? {
            val longest = maxOf(source.width, source.height)
            val bitmap = if (source.config == Bitmap.Config.HARDWARE) {
                checkNotNull(source.copy(Bitmap.Config.ARGB_8888, false))
            } else source
            try {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                val encoded = ByteArrayOutputStream()
                val qualities = intArrayOf(88, 76, 64, 50, 36)
                for (side in listOf(MAX_PHOTO_SIDE, 400, 336, 256, 160).map { minOf(it, longest) }.distinct()) {
                    val width = (source.width.toDouble() * side / longest).roundToInt().coerceAtLeast(1)
                    val height = (source.height.toDouble() * side / longest).roundToInt().coerceAtLeast(1)
                    val thumbnail = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        thumbnail.eraseColor(Color.WHITE)
                        Canvas(thumbnail).drawBitmap(bitmap, null, Rect(0, 0, width, height), paint)
                        for (quality in qualities) {
                            // Keep fine strokes legible by reducing resolution before using the lowest quality.
                            if (side > 336 && quality < 50) break
                            encoded.reset()
                            if (thumbnail.compress(Bitmap.CompressFormat.JPEG, quality, encoded) && encoded.size() <= MAX_PHOTO_BYTES) {
                                return Base64.encodeToString(encoded.toByteArray(), Base64.NO_WRAP)
                            }
                        }
                    } finally {
                        thumbnail.recycle()
                    }
                }
                return null
            } finally {
                if (bitmap !== source) bitmap.recycle()
            }
        }
    }
}

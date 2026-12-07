package app.lesson.diary

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.postprocess.CTCDecoder
import java.io.IOException
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

internal object DiaryHandwrittenHomework {
    private const val ASSETS = "ocr/diary/cyrillic-line"
    private const val MODEL_HEIGHT = 128
    private val page = Regex("""(?iu)(?<![\p{L}\d])с\.?\s*(\d{1,3})(?!\d)""")

    suspend fun refine(context: Context, image: Bitmap, rows: List<LocatedDiaryRow>): List<DiaryRow> {
        val candidates = rows.indices.filter { index ->
            val row = rows[index]
            row.assignmentBoxes.isNotEmpty() && row.entry.homework.none { it.lowercaseChar() in "ăâîșşțţ" }
        }.take(32)
        if (candidates.isEmpty()) return rows.map(LocatedDiaryRow::entry)
        val result = rows.map(LocatedDiaryRow::entry).toMutableList()
        try {
            val labels = JSONArray(context.assets.open("$ASSETS/labels.json").bufferedReader().use { it.readText() })
                .let { json -> (0 until json.length()).map(json::getString) }
            val environment = OrtEnvironment.getEnvironment()
            val model = context.assets.open("$ASSETS/inference.onnx").use { it.readBytes() }
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(2)
                environment.createSession(model, options).use { session ->
                    for (index in candidates) {
                        currentCoroutineContext().ensureActive()
                        val row = rows[index]
                        val recognized = row.assignmentBoxes.take(8).map { box ->
                            readBox(image, box) { bitmap -> infer(bitmap, environment, session, labels) }
                        }
                        if (recognized.isEmpty() || recognized.any { it == null }) continue
                        val homework = recognized.filterNotNull().joinToString(" ")
                        if (DiaryLayout.filled(homework) && homework.count(Char::isLetterOrDigit) >=
                            row.entry.homework.count(Char::isLetterOrDigit) * .6f) {
                            result[index] = row.entry.copy(homework = homework)
                        }
                    }
                }
            }
        } catch (_: OrtException) {
            return result
        } catch (_: IOException) {
            return result
        }
        return result
    }

    private fun readBox(image: Bitmap, box: DiaryBox, recognize: (Bitmap) -> Pair<String, Float>): String? {
        val x = floor(box.left).toInt().coerceIn(0, image.width - 1)
        val y = floor(box.top).toInt().coerceIn(0, image.height - 1)
        val width = ceil(box.right).toInt().coerceIn(x, image.width) - x
        val height = ceil(box.bottom).toInt().coerceIn(y, image.height) - y
        if (width < 16 || height < 9 || width.toFloat() < height * 1.3f) return null
        val line = Bitmap.createBitmap(image, x, y, width, height)
        try {
            val full = recognize(line)
            val parts = if (width >= height * 4f) splitAtSpaces(line) else emptyList()
            val split = parts.takeIf { it.size in 2..10 }?.map { part ->
                val word = Bitmap.createBitmap(line, part.x, part.y, part.width, part.height)
                try { recognize(word) } finally { if (word !== line) word.recycle() }
            }.orEmpty()
            val splitText = split.joinToString(" ") { it.first.trim() }
            val fullPages = page.findAll(full.first).map { it.groupValues[1] }.toSet()
            val splitPages = page.findAll(splitText).map { it.groupValues[1] }.toSet()
            if (split.isNotEmpty() && split.all { it.first.isNotBlank() && it.second >= .60f } &&
                split.map { it.second }.average() >= .70 && splitPages.containsAll(fullPages) && splitPages.size > fullPages.size) {
                return splitText
            }
            return full.first.trim().takeIf { full.second >= .71f && DiaryLayout.filled(it) }
        } finally {
            if (line !== image) line.recycle()
        }
    }

    private data class Region(val x: Int, val y: Int, val width: Int, val height: Int)

    /** A local contrast mask uses the red channel to suppress the diary's pale red rules. */
    private fun splitAtSpaces(line: Bitmap): List<Region> {
        val width = line.width
        val height = line.height
        val pixels = IntArray(width * height)
        line.getPixels(pixels, 0, width, 0, 0, width, height)
        val red = ByteArray(pixels.size) { (pixels[it] shr 16).toByte() }
        val background = ByteArray(red.size)
        val source = Mat(height, width, CvType.CV_8UC1)
        val blurred = Mat()
        try {
            source.put(0, 0, red)
            Imgproc.GaussianBlur(source, blurred, Size(0.0, 0.0), (height * .05).coerceIn(3.0, 12.0))
            blurred.get(0, 0, background)
        } finally {
            source.release()
            blurred.release()
        }
        val ink = BooleanArray(red.size) { (background[it].toInt() and 255) - (red[it].toInt() and 255) >= 10 }
        val columns = IntArray(width)
        for (row in 0 until height) {
            for (column in 0 until width) if (ink[row * width + column]) columns[column]++
        }
        val spans = mutableListOf<IntRange>()
        val gap = (height * .17).roundToInt().coerceAtLeast(9)
        var first = -1
        var last = -1
        for (column in columns.indices) {
            if (columns[column] < (height / 45).coerceAtLeast(2)) continue
            if (first < 0 || column - last >= gap) {
                if (first >= 0) spans += first..last
                first = column
            }
            last = column
        }
        if (first >= 0) spans += first..last
        return spans.mapNotNull { span ->
            if (span.last - span.first < 6) return@mapNotNull null
            val visibleRows = (0 until height).filter { row ->
                span.count { column -> ink[row * width + column] } >= 3
            }
            if (visibleRows.size < 9) return@mapNotNull null
            val pad = ((visibleRows.last() - visibleRows.first()) / 8).coerceAtLeast(5)
            val left = (span.first - pad).coerceAtLeast(0)
            val top = (visibleRows.first() - pad * 2).coerceAtLeast(0)
            val right = (span.last + pad + 1).coerceAtMost(width)
            val bottom = (visibleRows.last() + pad + 1).coerceAtMost(height)
            Region(left, top, right - left, bottom - top)
        }
    }

    private fun infer(bitmap: Bitmap, env: OrtEnvironment, session: OrtSession, labels: List<String>): Pair<String, Float> {
        val width = (MODEL_HEIGHT * bitmap.width.toFloat() / bitmap.height).toInt().coerceIn(16, 1800)
        val resized = Bitmap.createScaledBitmap(bitmap, width, MODEL_HEIGHT, true)
        val pixels = IntArray(width * MODEL_HEIGHT)
        try { resized.getPixels(pixels, 0, width, 0, 0, width, MODEL_HEIGHT) }
        finally { if (resized !== bitmap) resized.recycle() }
        val values = FloatArray(pixels.size) { index ->
            val p = pixels[index]
            val grey = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) / 256f
            grey / 127.5f - 1f
        }
        val shape = longArrayOf(1, 1, MODEL_HEIGHT.toLong(), width.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape).use { input ->
            session.run(mapOf("line" to input)).use { result ->
                val output = result[0] as OnnxTensor
                val scores = output.floatBuffer
                return CTCDecoder.decode(FloatArray(scores.remaining()).also { scores.get(it) }, output.info.shape, labels).single()
            }
        }
    }
}

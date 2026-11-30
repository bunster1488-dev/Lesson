package app.lesson.diary

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.model.OCRResult
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class OcrCandidate(val text: String, val confidence: Float)
data class DiaryOcrResult(val cyrillic: List<OcrCandidate>, val latin: List<OcrCandidate>, val elapsedMs: Long, val source: String = "PP-OCRv6 · local")

/** Two independent PP-OCRv6 recognition heads share the same on-device text detector. */
object DiaryOcr {
    suspend fun recognize(context: Context, bitmap: Bitmap): DiaryOcrResult = withContext(Dispatchers.Default) {
        check(OpenCVUtils.init(context)) { "OpenCV native library unavailable" }
        val start = System.currentTimeMillis()
        val candidates = mutableListOf<List<OcrCandidate>>()
        val configs = listOf(
            "cyrillic" to "ocr/ppocrv6/tiny/rec/cyrillic/inference.yml",
            "latin" to "ocr/ppocrv6/tiny/rec/latin/inference.yml"
        )
        for ((language, yml) in configs) {
            val engine = PaddleOCR.create(
                context,
                PaddleOCRConfig(detLimitSideLen = 64, detMaxSideLimit = 2400, recBatchSize = 4),
                EngineConfig(numThreads = 3),
                "ocr/ppocrv6/tiny/det/inference.onnx",
                "ocr/ppocrv6/tiny/rec/$language/inference.onnx",
                yml
            )
            try {
                candidates += engine.recognize(bitmap).results
                    .filter { it.text.isNotBlank() }
                    .map { OcrCandidate(it.text.trim(), it.confidence.coerceIn(0f, 1f)) }
            } finally { engine.release() }
        }
        DiaryOcrResult(candidates[0], candidates[1], System.currentTimeMillis() - start)
    }

    fun merge(cyrillic: List<OcrCandidate>, latin: List<OcrCandidate>): String {
        // Both models return the same detected line order; choose by script fit and confidence,
        // while keeping confidence low for manual review instead of inventing missing text.
        return (0 until maxOf(cyrillic.size, latin.size)).mapNotNull { index ->
            val ru = cyrillic.getOrNull(index)
            val en = latin.getOrNull(index)
            when {
                ru == null -> en
                en == null -> ru
                else -> {
                    val ruCount = ru.text.count { it in 'А'..'я' || it == 'Ё' || it == 'ё' }
                    val latCount = en.text.count { it in 'A'..'z' }
                    when {
                        ruCount > latCount -> ru
                        latCount > ruCount -> en
                        ru.confidence >= en.confidence -> ru
                        else -> en
                    }
                }
            }
        }.joinToString("\n") { candidate ->
            val mark = if (candidate.confidence < .55f) " [?]" else ""
            candidate.text + mark
        }
    }
}

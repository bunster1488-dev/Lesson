package app.lesson.diary

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class OcrCandidate(val text: String, val confidence: Float, val box: DiaryBox? = null)
internal data class DiaryOcrResult(
    val cyrillic: List<OcrCandidate>, val latin: List<OcrCandidate>, val elapsedMs: Long, val source: String = "PP-OCRv6 · local",
    val diaryRows: List<DiaryRow>? = null,
)

/** Two independent PP-OCRv6 recognition heads share the same on-device text detector. */
internal object DiaryOcr {
    suspend fun recognize(
        context: Context, bitmap: Bitmap, diaryTable: Boolean = true, preferCyrillic: Boolean = false,
    ): DiaryOcrResult = withContext(Dispatchers.Default) {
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
                PaddleOCRConfig(detLimitSideLen = 64, detMaxSideLimit = 2400, recBatchSize = 4, recAlternateVertical = diaryTable),
                EngineConfig(numThreads = 3),
                "ocr/ppocrv6/tiny/det/inference.onnx",
                "ocr/ppocrv6/tiny/rec/$language/inference.onnx",
                yml
            )
            try {
                candidates += engine.recognize(bitmap).results
                    .mapNotNull { result ->
                        val points = result.box.points
                        val alternate = result.alternateVertical?.takeIf { (text, confidence) ->
                            confidence >= .45f && (DiaryLayout.weekday(text) != null || DiaryLayout.column(text) != null) &&
                                DiaryLayout.weekday(result.text) == null && DiaryLayout.column(result.text) == null
                        }
                        val (text, score) = alternate ?: (result.text to result.confidence)
                        if (text.isBlank()) return@mapNotNull null
                        OcrCandidate(text.trim(), score.coerceIn(0f, 1f), DiaryBox(
                            points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y },
                        ))
                    }
            } finally { engine.release() }
        }
        val rows = if (diaryTable && preferCyrillic) {
            val locations = DiaryLayout.locatedRows(choose(candidates[0], candidates[1], preferCyrillic = true))
            DiaryHandwrittenHomework.refine(context, bitmap, locations)
        } else null
        DiaryOcrResult(candidates[0], candidates[1], System.currentTimeMillis() - start, diaryRows = rows)
    }

    fun merge(cyrillic: List<OcrCandidate>, latin: List<OcrCandidate>): String =
        choose(cyrillic, latin, diaryTable = false).joinToString("\n") {
            it.text + if (it.confidence < .55f) " [?]" else ""
        }

    internal fun choose(
        cyrillic: List<OcrCandidate>,
        latin: List<OcrCandidate>,
        diaryTable: Boolean = true,
        preferCyrillic: Boolean = false,
    ): List<OcrCandidate> {
        if (cyrillic.isEmpty()) return latin
        if (latin.isEmpty()) return cyrillic
        fun select(ru: OcrCandidate, other: OcrCandidate): OcrCandidate {
            if (diaryTable) return better(ru, other, preferCyrillic)
            val ruCount = ru.text.count { it in 'А'..'я' || it == 'Ё' || it == 'ё' }
            val latCount = other.text.count { it in 'A'..'z' }
            return when {
                ruCount > latCount -> ru
                latCount > ruCount -> other
                ru.confidence >= other.confidence -> ru
                else -> other
            }
        }
        // Match the detector coordinates, as either head may drop a line the other recognized.
        if (cyrillic.all { it.box != null } && latin.all { it.box != null }) {
            return (cyrillic + latin).groupBy { it.box }.values.map { it.reduce(::select) }
        }
        return (0 until maxOf(cyrillic.size, latin.size)).mapNotNull { index ->
            val ru = cyrillic.getOrNull(index)
            val other = latin.getOrNull(index)
            if (ru != null && other != null) select(ru, other) else ru ?: other
        }
    }

    private fun better(left: OcrCandidate, right: OcrCandidate, preferCyrillic: Boolean): OcrCandidate {
        fun isTemplate(candidate: OcrCandidate) =
            DiaryLayout.column(candidate.text) != null || DiaryLayout.weekday(candidate.text) != null
        val leftTemplate = isTemplate(left)
        val rightTemplate = isTemplate(right)
        val cyrillic = left.text.count { it in 'А'..'я' || it == 'Ё' || it == 'ё' }
        val hasRomanianMarks = right.text.any { it.lowercaseChar() in "ăâîșşțţ" }
        val preferHandwriting = preferCyrillic && !leftTemplate && !rightTemplate && !hasRomanianMarks &&
            left.confidence >= .45f && cyrillic >= 3 && cyrillic * 3 >= left.text.count(Char::isLetter) * 2
        val leftScore = left.confidence + when {
            leftTemplate -> .18f
            preferHandwriting -> .22f
            else -> 0f
        }
        val rightScore = right.confidence + if (rightTemplate) .18f else 0f
        return if (leftScore >= rightScore) left else right
    }
}

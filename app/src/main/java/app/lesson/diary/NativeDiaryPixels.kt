package app.lesson.diary

import app.lesson.nativecore.LessonNativeLibrary
import kotlin.math.roundToInt

internal data class DiaryInkRegion(val x: Int, val y: Int, val width: Int, val height: Int)

internal object NativeDiaryPixels {
    internal val available get() = LessonNativeLibrary.available
    @Volatile private var hasRegionSymbol = true

    fun normalize(pixels: IntArray): FloatArray = FloatArray(pixels.size).also { values ->
        if (!available || !normalizeNative(pixels, values)) normalizeKotlin(pixels, values)
    }

    fun projectInk(red: ByteArray, background: ByteArray, width: Int, ink: BooleanArray, columns: IntArray) {
        if (!available || !projectInkNative(red, background, width, ink, columns)) {
            projectInkKotlin(red, background, width, ink, columns)
        }
    }

    fun inkRegions(red: ByteArray, background: ByteArray, width: Int): List<DiaryInkRegion> {
        if (available && hasRegionSymbol) {
            val gap = regionGap(red.size / width)
            val output = IntArray((width / gap + 1) * 4)
            val count = try {
                inkRegionsNative(red, background, IntArray(width), output, gap)
            } catch (_: LinkageError) {
                hasRegionSymbol = false
                -1
            }
            if (count >= 0) return List(count) { index ->
                val at = index * 4
                DiaryInkRegion(output[at], output[at + 1], output[at + 2], output[at + 3])
            }
        }
        return inkRegionsKotlin(red, background, width)
    }

    internal fun inkRegionsKotlin(red: ByteArray, background: ByteArray, width: Int): List<DiaryInkRegion> {
        val height = red.size / width
        val ink = BooleanArray(red.size)
        val columns = IntArray(width)
        projectInk(red, background, width, ink, columns)
        val spans = mutableListOf<IntRange>()
        val gap = regionGap(height)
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
            // Three ink pixels qualify a row; only its position and the row count matter.
            var firstRow = -1
            var lastRow = -1
            var visibleRows = 0
            for (row in 0 until height) {
                var marks = 0
                val offset = row * width
                for (column in span) {
                    if (ink[offset + column] && ++marks == 3) {
                        if (firstRow == -1) firstRow = row
                        lastRow = row
                        visibleRows++
                        break
                    }
                }
            }
            if (visibleRows < 9) return@mapNotNull null
            val pad = ((lastRow - firstRow) / 8).coerceAtLeast(5)
            val left = (span.first - pad).coerceAtLeast(0)
            val top = (firstRow - pad * 2).coerceAtLeast(0)
            val right = (span.last + pad + 1).coerceAtMost(width)
            val bottom = (lastRow + pad + 1).coerceAtMost(height)
            DiaryInkRegion(left, top, right - left, bottom - top)
        }
    }

    private fun regionGap(height: Int) = (height * .17).roundToInt().coerceAtLeast(9)

    internal fun normalizeKotlin(pixels: IntArray, values: FloatArray) {
        for (index in pixels.indices) {
            val p = pixels[index]
            val grey = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) / 256f
            values[index] = grey / 127.5f - 1f
        }
    }

    internal fun projectInkKotlin(red: ByteArray, background: ByteArray, width: Int, ink: BooleanArray, columns: IntArray) {
        columns.fill(0)
        var index = 0
        repeat(red.size / width) {
            for (column in 0 until width) {
                val hasInk = (background[index].toInt() and 255) - (red[index].toInt() and 255) >= 10
                ink[index] = hasInk
                if (hasInk) columns[column]++
                index++
            }
        }
    }

    external fun normalizeNative(pixels: IntArray, output: FloatArray): Boolean
    external fun projectInkNative(
        red: ByteArray,
        background: ByteArray,
        width: Int,
        ink: BooleanArray,
        columns: IntArray,
    ): Boolean

    private external fun inkRegionsNative(
        red: ByteArray,
        background: ByteArray,
        columns: IntArray,
        boxes: IntArray,
        gap: Int,
    ): Int
}

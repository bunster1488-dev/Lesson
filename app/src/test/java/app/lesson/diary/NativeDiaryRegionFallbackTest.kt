package app.lesson.diary

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeDiaryRegionFallbackTest {
    @Test fun blankNoiseAndUndersizedSpansProduceNoBoxes() {
        checkCrop(7, 0) { _, _ -> false }
        checkCrop(180, 64) { _, _ -> false }
        checkCrop(6, 20) { _, _ -> true }
        checkCrop(7, 8) { _, _ -> true }
        // Eight qualifying rows plus two widely spaced pixels on the ninth are not enough.
        checkCrop(7, 9) { x, y -> y < 8 || x == 0 || x == 6 }
        checkCrop(7, 9, DiaryInkRegion(0, 0, 7, 9)) { x, _ -> x == 0 || x == 3 || x == 6 }
    }

    @Test fun separatedRowsDeterminePaddingByDistanceNotCount() {
        checkCrop(45, 95, DiaryInkRegion(3, 0, 36, 95)) { x, y ->
            x in 13..28 && (y in 4..7 || y in 85..89)
        }
    }

    @Test fun exactColumnAndGapThresholdsDoNotMergeDistinctWords() {
        // At 135 rows a column needs three hits instead of two.
        val narrow = { x: Int, y: Int -> y < 9 && (x < 6 || y < 2) }
        checkCrop(7, 134, DiaryInkRegion(0, 0, 7, 14), ink = narrow)
        checkCrop(7, 135, ink = narrow)
        checkCrop(24, 9, DiaryInkRegion(0, 0, 24, 9)) { x, _ -> x in 1..7 || x in 15..21 }
        checkCrop(24, 9, DiaryInkRegion(0, 0, 13, 9), DiaryInkRegion(11, 0, 13, 9)) { x, _ ->
            x in 1..7 || x in 16..22
        }
    }

    @Test fun clippingSyntheticWordAgainstEachCropEdgePreservesBounds() {
        // One 39×19 word: all visible crops use the minimum five-pixel padding.
        for (left in listOf(0, 4, 18, 42, 43, 49)) for (top in listOf(0, 5, 17, 18, 26)) {
            for (width in listOf(6, 7, 19, 60)) for (height in listOf(8, 9, 17, 31)) {
                val x0 = maxOf(0, 10 - left)
                val y0 = maxOf(0, 7 - top)
                val x1 = minOf(width, 49 - left)
                val y1 = minOf(height, 26 - top)
                val word = { x: Int, y: Int -> x + left in 10..48 && y + top in 7..25 }
                if (x1 - x0 < 7 || y1 - y0 < 9) {
                    checkCrop(width, height, ink = word)
                } else {
                    val x = maxOf(0, x0 - 5)
                    val y = maxOf(0, y0 - 10)
                    val box = DiaryInkRegion(x, y, minOf(width, x1 + 5) - x, minOf(height, y1 + 5) - y)
                    checkCrop(width, height, box, ink = word)
                }
            }
        }
    }

    private fun checkCrop(width: Int, height: Int, vararg boxes: DiaryInkRegion, ink: (Int, Int) -> Boolean) {
        val background = ByteArray(width * height) { (128 + it % 128).toByte() }
        val red = ByteArray(background.size) { i ->
            // Ink is exactly at the ten-level threshold, with deterministic sub-threshold noise.
            val delta = if (ink(i % width, i / width)) 10 else i % 10
            (background[i] - delta).toByte()
        }
        val expected = boxes.toList()
        assertEquals(expected, NativeDiaryPixels.inkRegionsKotlin(red, background, width))
        assertEquals(expected, NativeDiaryPixels.inkRegions(red, background, width))
    }
}

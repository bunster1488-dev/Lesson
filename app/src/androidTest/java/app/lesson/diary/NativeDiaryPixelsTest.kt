package app.lesson.diary

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeDiaryPixelsTest {
    @Test fun rustMatchesKotlinAcrossDiaryLineWidths() {
        val required = InstrumentationRegistry.getArguments().getString("lessonRequireRust") == "true"
        if (required) assertTrue("The Rust OCR library must be loaded", NativeDiaryPixels.available)
        else assumeTrue(NativeDiaryPixels.available)

        val random = Random(8109)
        for (width in listOf(16, 37, 640, 1800)) {
            val size = width * 128
            val pixels = IntArray(size) { random.nextInt() }
            val red = random.nextBytes(size)
            val background = random.nextBytes(size)
            val expected = FloatArray(size)
            val actual = FloatArray(size)
            val expectedInk = BooleanArray(size)
            val actualInk = BooleanArray(size)
            val expectedColumns = IntArray(width)
            val actualColumns = IntArray(width)
            fun kotlinPass() {
                NativeDiaryPixels.normalizeKotlin(pixels, expected)
                NativeDiaryPixels.projectInkKotlin(red, background, width, expectedInk, expectedColumns)
            }
            fun rustPass(): Boolean =
                NativeDiaryPixels.normalizeNative(pixels, actual) &&
                    NativeDiaryPixels.projectInkNative(red, background, width, actualInk, actualColumns)

            kotlinPass()
            assertTrue(rustPass())
            assertArrayEquals(expected, actual, 0f)
            assertArrayEquals(expectedInk, actualInk)
            assertArrayEquals(expectedColumns, actualColumns)

            if (width == 1800) {
                repeat(60) { kotlinPass(); rustPass() }
                val kotlinTimes = mutableListOf<Long>()
                val rustTimes = mutableListOf<Long>()
                repeat(7) {
                    kotlinTimes += measureBatch { kotlinPass() }
                    rustTimes += measureBatch { rustPass() }
                }
                Log.i("LessonOcrBenchmark", "pixels=$size kotlinNs=${kotlinTimes.sorted()[3] / 25} rustNs=${rustTimes.sorted()[3] / 25}")
            }
        }
    }

    private inline fun measureBatch(run: () -> Unit): Long {
        val start = SystemClock.elapsedRealtimeNanos()
        repeat(25) { run() }
        return SystemClock.elapsedRealtimeNanos() - start
    }
}

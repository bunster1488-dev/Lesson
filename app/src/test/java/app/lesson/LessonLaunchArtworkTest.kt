package app.lesson

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LessonLaunchArtworkTest {
    @Suppress("DEPRECATION")
    private class FontProbe(
        base: Resources = RuntimeEnvironment.getApplication().resources,
        private val beforeLoad: () -> Unit = {},
    ) : Resources(base.assets, base.displayMetrics, base.configuration) {
        val calls = AtomicInteger()
        @Volatile var loader: Thread? = null

        override fun getFont(id: Int): Typeface {
            calls.incrementAndGet()
            loader = Thread.currentThread()
            beforeLoad()
            return super.getFont(id)
        }
    }

    @Test fun reducedMotionDoesNotRequestAFrameOrLoadFold() = runBlocking {
        val probe = FontProbe()
        val art = LessonLaunchArt(probe)
        animateLessonLaunch(
            awaitReducedMotion = { true },
            awaitVisible = { error("Reduced motion must not wait for the splash") },
            prepareWordmark = { art.prepareWordmark() },
            animatorsEnabled = { true },
            nextFrame = { error("Reduced motion must skip all animation frames") },
        ) { error("Reduced motion must skip all animation frames") }
        assertEquals(0, probe.calls.get())
    }

    @Test fun cancelledFontWorkCannotPublishALateTitleOrBlockTheBadge() = runBlocking {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val probe = FontProbe {
            started.countDown()
            check(resume.await(10, TimeUnit.SECONDS))
        }
        val art = LessonLaunchArt(probe)
        val bitmap = Bitmap.createBitmap(360, 420, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pixels = IntArray(bitmap.width * bitmap.height)
        fun checkBadge() {
            art.draw(canvas, 360f, 420f, 1f, LessonLaunchFrame(404f))
            bitmap.getPixels(pixels, 0, 360, 0, 0, 360, 420)
            assertTrue(pixels.count { it == 0xFFBCED8F.toInt() } > 200)
            assertTrue(pixels.none { it == 0xFFF3F6EE.toInt() })
        }
        try {
            val pending = launch(start = CoroutineStart.UNDISPATCHED) { art.prepareWordmark() }
            try {
                assertTrue(started.await(10, TimeUnit.SECONDS))
                checkBadge()
                pending.cancel()
            } finally {
                resume.countDown()
            }
            pending.join()
            checkBadge()
        } finally {
            bitmap.recycle()
        }
    }

    private fun drawPixels(art: LessonLaunchArt, ms: Float): IntArray {
        val bitmap = Bitmap.createBitmap(360, 420, Bitmap.Config.ARGB_8888)
        try {
            art.draw(Canvas(bitmap), 360f, 420f, 1f, LessonLaunchFrame(ms))
            return IntArray(360 * 420).also { bitmap.getPixels(it, 0, 360, 0, 0, 360, 420) }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun completingFoldAfterBadgeTravelCannotTeleportTheMarkOrFlashTheTitle() = runBlocking {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val probe = FontProbe {
            started.countDown()
            check(resume.await(10, TimeUnit.SECONDS))
        }
        val art = LessonLaunchArt(probe)
        val load = launch(start = CoroutineStart.UNDISPATCHED) { art.prepareWordmark() }
        val before = try {
            assertTrue(started.await(10, TimeUnit.SECONDS))
            drawPixels(art, 388f) // First draw can already be past the reveal.
        } finally {
            resume.countDown()
        }
        load.join()
        assertFalse(load.isCancelled)
        art.prepareWordmark()
        assertEquals(1, probe.calls.get())
        val after = drawPixels(art, 404f)
        assertEquals(0xFFBCED8F.toInt(), before[210 * 360 + 162]) // Centred L stem.
        assertEquals(0xFFBCED8F.toInt(), before[189 * 360 + 196]) // Upper bar.
        assertArrayEquals("Late Fold moved the already settled badge", before, after)
        assertTrue(after.none { it == 0xFFF3F6EE.toInt() })
    }

    @Test fun firstVisibleBadgeTravelChoosesTheVariantNotTheSubthresholdShutter() = runBlocking {
        val ready = LessonLaunchArt(FontProbe())
        ready.prepareWordmark()
        val justInTime = LessonLaunchArt(FontProbe())
        val still = LessonLaunchFrame(225f)
        assertTrue(still.badgeShutter > 0f)
        assertEquals(0f, still.reveal, 0f)
        assertArrayEquals(drawPixels(ready, 225f), drawPixels(justInTime, 225f))
        justInTime.prepareWordmark()

        val missed = LessonLaunchArt(FontProbe())
        assertTrue(LessonLaunchFrame(226f).reveal > 0f)
        val moving = drawPixels(ready, 226f)
        assertArrayEquals(moving, drawPixels(justInTime, 226f))
        assertFalse(moving.contentEquals(drawPixels(missed, 226f)))
        missed.prepareWordmark()
        val branded = drawPixels(ready, 404f)
        assertTrue(branded.count { it == 0xFFF3F6EE.toInt() } > 100)
        assertArrayEquals(branded, drawPixels(justInTime, 404f))
        assertArrayEquals(drawPixels(LessonLaunchArt(FontProbe()), 404f), drawPixels(missed, 404f))
    }

    @Test fun staticWindowHandsOffToTheSameMarkAndLastFrameLeavesTheAppUntouched() {
        val resources = FontProbe()
        val artwork = LessonLaunchArt(resources)
        val bitmap = Bitmap.createBitmap(360, 420, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pixels = IntArray(bitmap.width * bitmap.height)
        fun capture() = bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        fun frame(ms: Float) {
            artwork.draw(canvas, bitmap.width.toFloat(), bitmap.height.toFloat(), 1f, LessonLaunchFrame(ms))
            capture()
        }
        try {
            resources.getDrawable(R.drawable.lesson_launch_window, null).apply {
                setBounds(0, 0, bitmap.width, bitmap.height)
                draw(canvas)
            }
            capture()
            val window = pixels.copyOf()
            frame(0f)
            // Allow vector vs. path antialiasing, but catch a jumped or doubled launch mark.
            val changed = pixels.indices.count { abs(Color.green(pixels[it]) - Color.green(window[it])) > 40 }
            assertTrue("First-frame mismatch: $changed pixels", changed < 64)

            assertEquals(0, resources.calls.get())
            runBlocking { repeat(3) { launch { artwork.prepareWordmark() } } }
            assertEquals(1, resources.calls.get())
            assertNotSame(Thread.currentThread(), resources.loader)
            frame(404f)
            assertTrue("Missing mark", pixels.count { it == 0xFFBCED8F.toInt() } > 200)
            assertTrue("Missing Fold wordmark", pixels.count { it == 0xFFF3F6EE.toInt() } > 100)

            bitmap.eraseColor(Color.MAGENTA)
            frame(LessonLaunchFrame.DURATION_MS)
            assertTrue(pixels.all { it == Color.MAGENTA })
        } finally {
            bitmap.recycle()
        }
    }
}

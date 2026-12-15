package app.lesson

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The original 108-unit Lesson mark and Fold lockup. No video, offscreen buffer or blur API. */
internal class LessonLaunchArt(private val resources: Resources) {
    private val background = resources.getColor(R.color.lesson_launch_background, null)
    private val badge = resources.getColor(R.color.lesson_launcher_background, null)
    private val green = resources.getColor(R.color.lesson_launcher_foreground, null)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
    private val outline = Path()
    private val mask = Path()
    private val letter = Path().apply {
        moveTo(31f, 25f)
        lineTo(40.5f, 25f)
        quadTo(42.5f, 25f, 42.5f, 27f)
        lineTo(42.5f, 69f)
        quadTo(42.5f, 71f, 44.5f, 71f)
        lineTo(77f, 71f)
        quadTo(79f, 71f, 79f, 73f)
        lineTo(79f, 81f)
        quadTo(79f, 83f, 77f, 83f)
        lineTo(31f, 83f)
        quadTo(29f, 83f, 29f, 81f)
        lineTo(29f, 27f)
        quadTo(29f, 25f, 31f, 25f)
        close()
    }

    private class Wordmark(font: Typeface) {
        val light = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = font
            setFontVariationSettings("'wght' 580")
            color = 0xFFF3F6EE.toInt()
            textSize = 107f
        }
        val bold = Paint(light).apply { setFontVariationSettings("'wght' 760") }
        val wordWidth = bold.measureText("Lesson") + 8f
        val baseline = -Rect().apply { bold.getTextBounds("Lesson", 0, 6, this) }.exactCenterY()
    }

    private val preparation = Mutex()
    @Volatile private var wordmark: Wordmark? = null
    private var badgeOnly = false // Draw thread only; scoped to this launch.

    /** Load Fold off the draw thread. The badge needs neither a typeface nor text metrics. */
    suspend fun prepareWordmark() = preparation.withLock {
        if (wordmark != null) return@withLock
        val ready = withContext(Dispatchers.Default) {
            ensureActive()
            val font = resources.getFont(R.font.lesson_fold_display)
            ensureActive()
            Wordmark(font)
        }
        currentCoroutineContext().ensureActive()
        wordmark = ready
    }

    fun draw(canvas: Canvas, width: Float, height: Float, density: Float, frame: LessonLaunchFrame) {
        val unit = min(100f * density / 296f, min(width / 900f, height / 400f))
        canvas.drawColor((background and 0xFFFFFF) or ((frame.opacity * 255).roundToInt() shl 24))
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(unit, unit)
        // Once badge travel would be visible, never jump into an in-progress lockup.
        // A prepared wordmark stays ready, so only the fallback needs latching.
        val word = if (badgeOnly) null else wordmark
        if (!badgeOnly && word == null && frame.reveal > 0f) badgeOnly = true
        val travel = if (word == null) 0f else -(40f + word.wordWidth) / 2f
        val reveal = if (word == null) 0f else frame.reveal
        val cx = travel * reveal
        val cy = 23f * (1f - frame.entry)
        val size = 296f * (.93f + .07f * frame.entry) - 82f * reveal
        if (word != null && frame.unfold > 0f) {
            drawName(canvas, frame, word, travel + 147f, cx + size / 2f)
        }
        canvas.translate(cx - size / 2f, cy - size / 2f)
        canvas.scale(size / 108f, size / 108f)
        drawBadge(canvas, frame)
        shutter(canvas, travel * frame.badgeShutter * 108f / size) { exposure ->
            drawGlyph(canvas, frame, exposure * frame.opacity * frame.ink)
        }
        canvas.restore()
    }

    private fun drawBadge(canvas: Canvas, frame: LessonLaunchFrame) {
        // Dent only the right rim at each bar's landing. The bars and L never warp.
        outline.rewind()
        outline.moveTo(23.5f, .5f)
        outline.lineTo(84.5f, .5f)
        outline.cubicTo(97.2f, .5f, 107.5f, 10.8f, 107.5f - frame.edgeInset(23.5f), 23.5f)
        for (row in 1..20) {
            val y = 23.5f + row * 61f / 20f
            outline.lineTo(107.5f - frame.edgeInset(y), y)
        }
        outline.cubicTo(107.5f, 97.2f, 97.2f, 107.5f, 84.5f, 107.5f)
        outline.lineTo(23.5f, 107.5f)
        outline.cubicTo(10.8f, 107.5f, .5f, 97.2f, .5f, 84.5f)
        outline.lineTo(.5f, 23.5f)
        outline.cubicTo(.5f, 10.8f, 10.8f, .5f, 23.5f, .5f)
        outline.close()
        ink.color = badge
        ink.alpha = (frame.opacity * 255).roundToInt()
        canvas.drawPath(outline, ink)
        ink.color = 0xFF34412A.toInt()
        ink.alpha = (frame.opacity * 255).roundToInt()
        ink.style = Paint.Style.STROKE
        canvas.drawPath(outline, ink)
        ink.style = Paint.Style.FILL
    }

    private fun drawGlyph(canvas: Canvas, frame: LessonLaunchFrame, opacity: Float) {
        ink.color = green
        ink.alpha = (opacity * 255).roundToInt()
        canvas.save()
        if (frame.across < 1f) {
            mask.rewind()
            mask.addRect(28f, 24f, 45f, 24f + 60f * frame.down, Path.Direction.CW)
            mask.addRect(28f, 69f, 28f + 52f * frame.across, 84f, Path.Direction.CW)
            canvas.clipPath(mask)
        }
        canvas.drawPath(letter, ink)
        canvas.restore()
        ink.alpha = (opacity * frame.upperAlpha * 255).roundToInt()
        canvas.drawRoundRect(52.5f + frame.upperOffset, 25f, 79f + frame.upperOffset, 37f, 2f, 2f, ink)
        ink.alpha = (opacity * frame.lowerAlpha * 255).roundToInt()
        canvas.drawRoundRect(52.5f + frame.lowerOffset, 45f, 73f + frame.lowerOffset, 55.5f, 2f, 2f, ink)
    }

    private fun drawName(
        canvas: Canvas, frame: LessonLaunchFrame, word: Wordmark, finish: Float, badgeEdge: Float,
    ) = with(word) {
        val x = finish - 168f * (1f - frame.slide)
        canvas.save()
        canvas.translate(x, 14f * (1f - frame.slide))
        canvas.scale(1f + .038f * frame.pull, 1f - .028f * frame.pull)
        if (frame.unfold < 1f) {
            val start = (badgeEdge + 14f - x).coerceAtLeast(0f)
            val end = start + (wordWidth + 12f - start) * frame.unfold
            val curve = 34f * (1f - frame.unfold)
            mask.rewind()
            mask.moveTo(start, -44f)
            mask.lineTo(end - curve, -44f)
            mask.quadTo(end + curve, 0f, end - curve, 44f)
            mask.lineTo(start, 44f)
            mask.close()
            canvas.clipPath(mask)
        }
        shutter(canvas, 168f * frame.titleShutter) { exposure ->
            val alpha = frame.opacity * exposure * 255f
            light.alpha = (alpha * (1f - frame.unfold)).roundToInt()
            bold.alpha = (alpha * frame.unfold).roundToInt()
            if (light.alpha > 0) canvas.drawText("Lesson", 4f, baseline, light)
            canvas.drawText("Lesson", 4f, baseline, bold)
        }
        canvas.restore()
    }

    private inline fun shutter(canvas: Canvas, travel: Float, draw: (Float) -> Unit) {
        if (abs(travel) < 1f) {
            draw(1f)
            return
        }
        canvas.save()
        canvas.translate(-.24f * travel, 0f)
        draw(.14f)
        canvas.translate(.48f * travel, 0f)
        draw(.14f)
        canvas.restore()
        draw(.86f)
    }
}

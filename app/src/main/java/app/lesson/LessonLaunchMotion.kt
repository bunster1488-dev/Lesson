package app.lesson

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Start the visual clock from its own first frame, not from startup or preference I/O. */
internal suspend fun CoroutineScope.animateLessonLaunch(
    awaitReducedMotion: suspend () -> Boolean,
    awaitVisible: suspend () -> Unit,
    prepareWordmark: suspend () -> Unit,
    animatorsEnabled: () -> Boolean,
    nextFrame: suspend () -> Long,
    onFrame: (Float) -> Unit,
) {
    if (!animatorsEnabled() || awaitReducedMotion() || !animatorsEnabled()) return
    // Start Fold as soon as real preferences allow motion, but never wait for it.
    val wordmark = launch(start = CoroutineStart.UNDISPATCHED) { prepareWordmark() }
    try {
        awaitVisible()
        if (!animatorsEnabled()) return
        val start = nextFrame()
        if (!animatorsEnabled()) return
        onFrame(0f)
        while (animatorsEnabled()) {
            val ms = (nextFrame() - start) / 1_000_000f
            if (ms >= LessonLaunchFrame.DURATION_MS || !animatorsEnabled()) break
            onFrame(ms)
        }
    } finally {
        wordmark.cancel()
    }
}

/** Main-thread, process-local: an initial deep link or a restore also consumes this launch. */
internal class LessonLaunchGate {
    private var first = true

    fun take(launcher: Boolean, restoring: Boolean, animatorsEnabled: Boolean): Boolean {
        val play = first && launcher && !restoring && animatorsEnabled
        first = false
        return play
    }
}

/**
 * Native timing of render_lesson_logo.py (lockup, spring + edge flex + shutter).
 * Keep the original cue spacing, compress 0.96 s of movement into 400 ms, omit the video hold.
 */
internal class LessonLaunchFrame(elapsedMs: Float) {
    companion object {
        const val DURATION_MS = 510f
        fun opacityAt(elapsedMs: Float) = 1f - ease((elapsedMs - 410f) / 100f)

        private const val DAMPING = .56f
        private const val PEAK = .178f
        private val decay = DAMPING / sqrt(1f - DAMPING * DAMPING)
        private val landing = PEAK * (1f - atan(1f / decay) / PI.toFloat())

        private fun ease(value: Float): Float {
            val x = value.coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        private fun out(value: Float): Float {
            val x = 1f - value.coerceIn(0f, 1f)
            return 1f - x * x * x
        }

        private fun spring(age: Float): Float {
            if (age <= 0f) return 0f
            if (age >= .36f) return 1f
            val phase = PI.toFloat() * age / PEAK
            val residual = exp(-decay * phase) * (cos(phase) + decay * sin(phase))
            return 1f - residual * (1f - ease((age - .22f) / .14f))
        }

        private fun pulse(age: Float): Float {
            if (age <= 0f || age >= .29f) return 0f
            if (age < .06f) return ease(age / .06f)
            val t = age - .06f
            return exp(-20f * t) * (cos(27f * t) + 20f / 27f * sin(27f * t)) *
                (1f - ease((age - .23f) / .06f))
        }
    }

    private val t = elapsedMs * (.96f / 400f)
    val opacity = opacityAt(elapsedMs)
    val entry = spring(t)
    val ink = .72f + .28f * out(t / .18f)
    val down = .24f + .76f * out((t - .015f) / .31f)
    val across = out((t - .135f) / .30f)
    val upperOffset = 8f * (1f - spring(t - .15f))
    val lowerOffset = 8f * (1f - spring(t - .23f))
    val upperAlpha = out((t - .15f) / .13f)
    val lowerAlpha = out((t - .23f) / .13f)
    private val upperDent = 1.65f * pulse(t - .15f - landing)
    private val lowerDent = 1.25f * pulse(t - .23f - landing)
    val reveal = spring(t - .54f)
    val slide = spring(t - .60f)
    val unfold = out((t - .60f) / .15f)
    val pull = sin(PI.toFloat() * ((t - .60f) / .19f).coerceIn(0f, 1f))

    // Two faint flanking samples approximate the 13 ms shutter, without a bitmap/filter pass.
    val badgeShutter = spring(t - .54f + .005f) - spring(t - .54f - .008f)
    val titleShutter = spring(t - .60f + .005f) - spring(t - .60f - .008f)

    fun edgeInset(y: Float): Float {
        fun falloff(distance: Float): Float {
            val strength = (1f - distance * distance / (23f * 23f)).coerceAtLeast(0f)
            return strength * strength
        }
        return upperDent * falloff(y - 31f) + lowerDent * falloff(y - 50.25f)
    }
}

package app.lesson

import android.animation.ValueAnimator
import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import app.lesson.ui.LessonViewModel
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// A starting window is not guaranteed on every launcher/OEM path. Bound that
// optional handshake so a missing callback cannot hide an otherwise ready app.
private const val SPLASH_HANDOFF_LIMIT_MS = 120L

/** Decorative only: the app is composed immediately and receives even the first touch. */
@Composable
internal fun LessonLaunch(
    model: LessonViewModel, elapsed: MutableFloatState, platformSplashRemoved: Deferred<Unit>?, dismiss: () -> Unit,
) {
    val resources = LocalContext.current.resources
    val art = remember(resources) { LessonLaunchArt(resources) }
    LaunchedEffect(model, art, platformSplashRemoved) {
        animateLessonLaunch(
            awaitReducedMotion = { model.preferences.filterNotNull().first().reducedMotion },
            awaitVisible = {
                // Give the app its first ready frame. On API 31+ the native still
                // may cover that frame: start the clock only after the handoff.
                withFrameNanos { }
                if (platformSplashRemoved != null && !platformSplashRemoved.isCompleted) {
                    withTimeoutOrNull(SPLASH_HANDOFF_LIMIT_MS) { platformSplashRemoved.await() }
                }
            },
            prepareWordmark = {
                try {
                    art.prepareWordmark()
                } catch (_: Resources.NotFoundException) {
                    // A font failure uses the animated badge, not an app crash.
                }
            },
            animatorsEnabled = ValueAnimator::areAnimatorsEnabled,
            nextFrame = { withFrameNanos { it } },
        ) { elapsed.floatValue = it }
        dismiss()
    }
    Canvas(Modifier.fillMaxSize()) {
        art.draw(drawContext.canvas.nativeCanvas, size.width, size.height, density, LessonLaunchFrame(elapsed.floatValue))
    }
}

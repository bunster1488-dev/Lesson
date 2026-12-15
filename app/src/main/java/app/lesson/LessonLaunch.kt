package app.lesson

import android.animation.ValueAnimator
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Decorative only: the app is composed immediately and receives even the first touch. */
@Composable
internal fun LessonLaunch(model: LessonViewModel, elapsed: MutableFloatState, dismiss: () -> Unit) {
    val resources = LocalContext.current.resources
    val art = remember(resources) { LessonLaunchArt(resources) }
    LaunchedEffect(model, art) {
        val start = withFrameNanos { it }
        // Never animate on default settings while the user's real preference is still loading.
        val preferences = model.preferences.filterNotNull().first()
        animateLessonLaunch(art, start, preferences.reducedMotion) { elapsed.floatValue = it }
        dismiss()
    }
    Canvas(Modifier.fillMaxSize()) {
        art.draw(drawContext.canvas.nativeCanvas, size.width, size.height, density, LessonLaunchFrame(elapsed.floatValue))
    }
}

internal suspend fun CoroutineScope.animateLessonLaunch(
    art: LessonLaunchArt, start: Long, reducedMotion: Boolean, onFrame: (Float) -> Unit,
) {
    if (reducedMotion) return
    var loading: Job? = null
    try {
        while (ValueAnimator.areAnimatorsEnabled()) {
            val ms = withFrameNanos { (it - start) / 1_000_000f }
            if (ms >= LessonLaunchFrame.DURATION_MS) break
            // Don't start a font load for a skipped or already expired animation.
            if (loading == null) loading = launch { art.prepareWordmark() }
            onFrame(ms)
        }
    } finally {
        loading?.cancel()
    }
}

package app.lesson.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import app.lesson.ai.TripleSwipeCounter

@Composable
internal fun Modifier.tripleUpSwipeGesture(
    enabled: Boolean,
    onProgress: (Int) -> Unit,
    onComplete: () -> Unit,
    onWrongDirection: () -> Unit = {},
): Modifier {
    val latestProgress = rememberUpdatedState(onProgress)
    val latestComplete = rememberUpdatedState(onComplete)
    val latestWrongDirection = rememberUpdatedState(onWrongDirection)
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val counter = TripleSwipeCounter(sequenceTimeoutMs = 3_000L)
        val minDistance = 40.dp.toPx()
        val maxHorizontalDrift = 140.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var last = down
            var multiTouch = false
            var pointerLost = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) multiTouch = true
                val tracked = event.changes.firstOrNull { it.id == down.id }
                if (tracked == null) pointerLost = true else last = tracked
            } while (event.changes.any { it.pressed })
            val dx = last.position.x - down.position.x
            val dy = last.position.y - down.position.y
            val duration = last.uptimeMillis - down.uptimeMillis
            val verticalSwipe = !multiTouch && !pointerLost && abs(dy) >= minDistance &&
                abs(dx) <= maxHorizontalDrift && abs(dy) >= abs(dx) * 1.08f && duration in 0L..900L
            val complete = counter.record(verticalSwipe && dy < 0, last.uptimeMillis)
            if (verticalSwipe && dy > 0) latestWrongDirection.value()
            latestProgress.value(counter.count)
            if (complete) latestComplete.value()
        }
    }
}

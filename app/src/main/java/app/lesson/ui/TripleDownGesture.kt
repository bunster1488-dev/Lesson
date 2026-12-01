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
import app.lesson.ai.TripleDownSwipeCounter

@Composable
internal fun Modifier.tripleDownSwipeGesture(
    enabled: Boolean,
    onProgress: (Int) -> Unit,
    onComplete: () -> Unit
): Modifier {
    val latestProgress = rememberUpdatedState(onProgress)
    val latestComplete = rememberUpdatedState(onComplete)
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        val counter = TripleDownSwipeCounter(sequenceTimeoutMs = 8_000L)
        val minDistance = 40.dp.toPx()
        val maxHorizontalDrift = 120.dp.toPx()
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
            val validDown = !multiTouch && !pointerLost && dy >= minDistance &&
                abs(dx) <= maxHorizontalDrift && dy >= abs(dx) * 1.15f && duration in 40L..3_000L
            val complete = counter.record(validDown, last.uptimeMillis)
            latestProgress.value(counter.count)
            if (complete) latestComplete.value()
        }
    }
}

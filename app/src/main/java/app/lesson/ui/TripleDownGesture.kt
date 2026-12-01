package app.lesson.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import app.lesson.ai.TripleDownSwipeCounter

internal fun Modifier.tripleDownSwipeGesture(
    enabled: Boolean,
    onProgress: (Int) -> Unit,
    onComplete: () -> Unit
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    val counter = TripleDownSwipeCounter(sequenceTimeoutMs = 6_000L)
    val minDistance = 72.dp.toPx()
    val maxHorizontalDrift = 84.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var last = down
        var multiTouch = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) multiTouch = true
            last = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
        } while (event.changes.any { it.pressed })
        val dx = last.position.x - down.position.x
        val dy = last.position.y - down.position.y
        val duration = last.uptimeMillis - down.uptimeMillis
        val validDown = !multiTouch && dy >= minDistance &&
            abs(dx) <= maxHorizontalDrift && duration in 60L..1_500L
        val complete = counter.record(validDown, last.uptimeMillis)
        onProgress(counter.count)
        if (complete) onComplete()
    }
}

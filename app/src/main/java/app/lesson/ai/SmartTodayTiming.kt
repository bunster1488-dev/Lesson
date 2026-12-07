package app.lesson.ai

import kotlin.math.abs

internal enum class SmartTimingStatus { ACTIVE, PAUSED, INTERRUPTED, COMPLETED }
internal enum class SmartIntervalKind { ACTIVE, BREAK }

internal data class SmartClockReading(
    val wallTimeMillis: Long,
    val elapsedRealtimeMillis: Long,
    val bootCount: Int?,
)

internal data class SmartTimeInterval(
    val stepIndex: Int,
    val kind: SmartIntervalKind,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val durationMillis: Long,
) {
    val hasReliableWallTime: Boolean
        get() = endedAtMillis >= startedAtMillis && abs(endedAtMillis - startedAtMillis - durationMillis) <= 2_000L
}

internal data class SmartOpenInterval(
    val stepIndex: Int,
    val kind: SmartIntervalKind,
    val started: SmartClockReading,
    val checkpoint: SmartClockReading = started,
) {
    fun elapsedMillis(elapsedRealtimeMillis: Long): Long =
        (elapsedRealtimeMillis - started.elapsedRealtimeMillis).coerceAtLeast(0)

    fun close(at: SmartClockReading): SmartTimeInterval =
        SmartTimeInterval(stepIndex, kind, started.wallTimeMillis, at.wallTimeMillis, elapsedMillis(at.elapsedRealtimeMillis))
}

internal data class SmartRunTiming(
    val intervals: List<SmartTimeInterval> = emptyList(),
    val open: SmartOpenInterval? = null,
    val correctionsMillis: Map<Int, Long> = emptyMap(),
    val firstTrackedStepIndex: Int = 0,
) {
    fun activeMillis(stepIndex: Int): Long =
        correctionsMillis[stepIndex] ?: intervals.sumOf {
            if (it.stepIndex == stepIndex && it.kind == SmartIntervalKind.ACTIVE) it.durationMillis else 0L
        }

    fun checkpoint(at: SmartClockReading): SmartRunTiming {
        val interval = open ?: return this
        return copy(open = interval.copy(checkpoint = at))
    }

    fun transition(stepIndex: Int, kind: SmartIntervalKind?, at: SmartClockReading): SmartRunTiming =
        close(at).copy(open = kind?.let { SmartOpenInterval(stepIndex, it, at) })

    fun restore(at: SmartClockReading): SmartRunTiming {
        val interval = open ?: return this
        // A monotonic reading survives process death and resets when the device boots.
        val checkpoint = interval.checkpoint
        if (at.bootCount != null && at.bootCount == checkpoint.bootCount &&
            at.elapsedRealtimeMillis >= checkpoint.elapsedRealtimeMillis
        ) return this
        return close(checkpoint)
    }

    private fun close(at: SmartClockReading): SmartRunTiming {
        val interval = open ?: return this
        val closed = interval.close(at)
        return copy(intervals = intervals + closed, open = null)
    }
}

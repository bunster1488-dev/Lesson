package app.lesson.data

import app.lesson.ai.SMART_TODAY_HISTORY_LIMIT
import app.lesson.ai.SmartIntervalKind
import app.lesson.ai.SmartRun
import app.lesson.ai.SmartTimeInterval
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class HomeTimeSummary(
    val activeMillis: Long,
    val breakMillis: Long,
    val plannedMillis: Long,
    val manualAdjustmentMillis: Long,
    val measuredSessions: Int,
    val sessionsWithUnknownTime: Int,
    val subjectMillis: Map<Long, Long>,
    val possiblyIncompleteThrough: LocalDate? = null,
)

internal object HomeStudyTime {
    private data class Boundary(
        val moment: Long,
        val kind: SmartIntervalKind,
        val subjectId: Long?,
        val delta: Int,
    )

    fun summarize(runs: List<SmartRun>, dates: ClosedRange<LocalDate>, zone: ZoneId): HomeTimeSummary {
        require(dates.start <= dates.endInclusive)
        val start = dates.start.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = dates.endInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val boundaries = mutableListOf<Boundary>()
        var planned = 0L
        var adjustment = 0L
        var measured = 0
        var unknown = 0
        val completed = runs.filter(SmartRun::finished).distinctBy(SmartRun::startedAt)
        for (run in completed) {
            val beganInPeriod = run.startedAt in start until end
            if (beganInPeriod) planned += run.plan.steps.sumOf { it.plannedMinutes.toLong() * 60_000L }
            val timing = run.timing
            if (timing == null) {
                if (beganInPeriod) unknown++
                continue
            }
            val valid = timing.intervals.mapNotNull { interval ->
                reliableEnd(interval)?.let { interval to it }
            }
            val relevant = valid.filter { (interval, finishes) -> finishes > start && interval.startedAtMillis < end }
            if (relevant.isNotEmpty()) measured++
            if (beganInPeriod && (valid.size != timing.intervals.size || relevant.isEmpty() || timing.firstTrackedStepIndex > 0)) {
                unknown++
            }
            for ((interval, finishes) in relevant) {
                val subject = run.plan.steps.getOrNull(interval.stepIndex)?.subjectId
                boundaries += Boundary(maxOf(start, interval.startedAtMillis), interval.kind, subject, 1)
                boundaries += Boundary(minOf(end, finishes), interval.kind, subject, -1)
            }
            for ((step, corrected) in timing.correctionsMillis) {
                val stepIntervals = timing.intervals.filter { it.stepIndex == step && it.kind == SmartIntervalKind.ACTIVE }
                val belongsToPeriod = if (stepIntervals.isEmpty()) beganInPeriod else stepIntervals.all {
                    val finishes = reliableEnd(it)
                    finishes != null && it.startedAtMillis >= start && finishes <= end
                }
                if (belongsToPeriod) adjustment += corrected - stepIntervals.sumOf(SmartTimeInterval::durationMillis)
            }
        }

        var activeTime = 0L
        var breakTime = 0L
        var pauses = 0
        var previous = start
        val active = mutableMapOf<Long?, Int>()
        val subjects = mutableMapOf<Long, Long>()
        for ((moment, edges) in boundaries.groupBy(Boundary::moment).toSortedMap()) {
            val duration = moment - previous
            if (active.isNotEmpty()) {
                activeTime += duration
                active.keys.singleOrNull()?.let { subjects[it] = subjects.getOrDefault(it, 0L) + duration }
            } else if (pauses > 0) {
                breakTime += duration
            }
            for (edge in edges) {
                if (edge.kind == SmartIntervalKind.BREAK) pauses += edge.delta
                else {
                    val count = active.getOrDefault(edge.subjectId, 0) + edge.delta
                    if (count == 0) active.remove(edge.subjectId) else active[edge.subjectId] = count
                }
            }
            previous = moment
        }
        val possiblyIncompleteThrough = completed.takeIf { it.size >= SMART_TODAY_HISTORY_LIMIT }
            ?.minOfOrNull(SmartRun::startedAt)
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?.takeIf { dates.start <= it }
        return HomeTimeSummary(activeTime, breakTime, planned, adjustment, measured, unknown, subjects.toMap(),
            possiblyIncompleteThrough)
    }

    private fun reliableEnd(interval: SmartTimeInterval): Long? {
        if (!interval.hasReliableWallTime || interval.durationMillis <= 0 ||
            interval.startedAtMillis > Long.MAX_VALUE - interval.durationMillis
        ) return null
        return interval.startedAtMillis + interval.durationMillis
    }
}

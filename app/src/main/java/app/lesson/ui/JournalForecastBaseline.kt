package app.lesson.ui

import app.lesson.data.GradeEntity

internal data class JournalForecastBaseline(
    val latestMax: Double?,
    val totalWeight: Double,
    val weightedScore: Double,
)

/** Preserve journal order for both sums and the first row on a date tie. */
internal fun journalForecastBaseline(grades: List<GradeEntity>, subjectId: Long): JournalForecastBaseline {
    var latest: GradeEntity? = null
    var totalWeight = 0.0
    var weightedScore = 0.0
    for (grade in grades) {
        if (grade.subjectId != subjectId) continue
        if (latest == null || grade.dateEpochDay > latest.dateEpochDay) latest = grade
        totalWeight += grade.weight
        weightedScore += (grade.value / grade.maxValue) * grade.weight
    }
    return JournalForecastBaseline(latest?.maxValue, totalWeight, weightedScore)
}

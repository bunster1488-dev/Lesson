package app.lesson.ui

/** Compact caption only. The clock and its spoken description still use exact seconds. */
internal fun Words.activeLessonRemainingLabel(remainingSeconds: Int): String {
    if (remainingSeconds <= 0) return t("Lesson over", "УРОК ОКОНЧЕН", "LECȚIA S-A ÎNCHEIAT")
    if (remainingSeconds < 60) return t("Less than a minute left", "МЕНЬШЕ МИНУТЫ", "MAI PUȚIN DE UN MINUT")

    val minutes = remainingSeconds / 60
    val singularRu = minutes % 10 == 1 && minutes % 100 != 11
    return t(
        if (minutes == 1) "1 minute remaining" else "$minutes minutes remaining",
        if (singularRu) "ОСТАЛАСЬ $minutes МИНУТА" else "ОСТАЛОСЬ $minutes МИН",
        if (minutes == 1) "MAI E UN MINUT" else "MAI SUNT $minutes MIN",
    )
}

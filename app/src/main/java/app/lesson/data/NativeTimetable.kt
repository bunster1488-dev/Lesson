package app.lesson.data

import app.lesson.nativecore.LessonNativeLibrary

internal object NativeTimetable {
    private const val BUCKETS = 14
    private const val HEADER = BUCKETS + 1
    @Volatile private var hasSymbol = true

    fun buckets(lessons: List<LessonEntity>): Array<List<LessonEntity>>? {
        if (lessons.isEmpty() || !hasSymbol || !LessonNativeLibrary.available) return null
        val packed = IntArray(lessons.size) { index ->
            val lesson = lessons[index]
            val week = when (lesson.recurrence) {
                LessonRecurrence.WEEKLY -> 0
                LessonRecurrence.WEEK_A -> 1
                LessonRecurrence.WEEK_B -> 2
            }
            (lesson.startMinute shl 5) or ((lesson.dayOfWeek - 1) shl 2) or week
        }
        val result = IntArray(HEADER + lessons.size * 2)
        val success = try {
            bucketsNative(packed, result)
        } catch (_: LinkageError) {
            hasSymbol = false
            false
        }
        if (!success) return null
        return Array(BUCKETS) { bucket ->
            val start = result[bucket]
            val end = result[bucket + 1]
            List(end - start) { offset -> lessons[result[HEADER + start + offset]] }
        }
    }

    private external fun bucketsNative(schedule: IntArray, output: IntArray): Boolean
}

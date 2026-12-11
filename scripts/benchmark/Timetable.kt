package app.lesson.data

import app.lesson.diary.NativeDiaryPixels
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random

@Volatile private var checksum = 0L

private fun sampleSchedule(): List<LessonEntity> {
    val random = Random(83)
    return (1..5).flatMap { day ->
        (0..11).map { slot ->
            val start = 480 + slot * 40 + random.nextInt(0, 10)
            LessonEntity(
                id = (day * 100 + slot).toLong(),
                subjectId = (slot % 9 + 1).toLong(),
                dayOfWeek = day,
                startMinute = start,
                durationMinutes = 35,
                recurrence = LessonRecurrence.entries[random.nextInt(3)],
            )
        }
    }.shuffled(random)
}

private fun consume(days: List<LocalDate>, lookup: (LocalDate) -> List<LessonEntity>): Long {
    var digest = 1L
    for (date in days) {
        for (lesson in lookup(date)) digest = digest * 31 + lesson.id + lesson.startMinute
    }
    return digest
}

private fun measure(repeats: Int, action: () -> Long): Double {
    val start = System.nanoTime()
    repeat(repeats) { checksum = action() }
    return (System.nanoTime() - start).toDouble() / repeats / 1_000
}

fun main() {
    val lessons = sampleSchedule()
    check(NativeTimetable.buckets(lessons) != null) { "Rust backend missing" }
    val kotlin = LessonTimetableIndex(lessons, useNative = false)
    val rust = LessonTimetableIndex(lessons)
    val year = (0L until 365L).map { LocalDate.of(2025, 12, 27).plusDays(it) }
    for ((i, date) in year.withIndex()) {
        val closure = i % 11 == 0
        val override = if (i % 7 == 0) TemporaryBellOverrideEntity(date.toEpochDay(), 70, 20) else null
        val direct = LessonTimetable.lessonsOn(lessons, date, closure, override)
        check(kotlin.lessonsOn(date, closure, override) == direct)
        check(rust.lessonsOn(date, closure, override) == direct)
    }
    println("Identical ordered results for 365 dates with A/B weeks, closures and bell overrides.")
    for (dayCount in listOf(7, 31, 365)) {
        val days = year.take(dayCount)
        val baseline = { consume(days) { LessonTimetable.lessonsOn(lessons, it) } }
        val kotlinCold = {
            val index = LessonTimetableIndex(lessons, useNative = false)
            consume(days, index::lessonsOn)
        }
        val rustCold = {
            val index = LessonTimetableIndex(lessons)
            consume(days, index::lessonsOn)
        }
        val hot = { consume(days, rust::lessonsOn) }
        val variants = listOf(baseline, kotlinCold, rustCold, hot)
        repeat(7) { for (variant in variants) measure(maxOf(350, 18_000 / dayCount), variant) }
        val samples = Array(variants.size) { mutableListOf<Double>() }
        repeat(9) { round ->
            for (offset in variants.indices) {
                val id = (round + offset) % variants.size
                samples[id] += measure(maxOf(1_400, 36_000 / dayCount), variants[id])
            }
        }
        val (before, jvm, native, cached) = samples.map { it.sorted()[it.size / 2] }
        println(String.format(Locale.ROOT,
            "%3d dates | original %7.2f µs | Kotlin indexed %7.2f µs | Rust + JNI indexed %7.2f µs | reused %7.2f µs | original/Rust %.2fx | original/reused %.2fx",
            dayCount, before, jvm, native, cached, before / native, before / cached,
        ))
    }
    check(checksum != 0L)
    benchmarkInkRegions()
}

private fun benchmarkInkRegions() {
    val random = Random(88)
    repeat(120) { sample ->
        val width = 50 + random.nextInt(500)
        val height = sample % 90 + 1
        val red = ByteArray(width * height) { 240.toByte() }
        val background = ByteArray(red.size) { (240 + random.nextInt(15)).toByte() }
        for (y in 0 until height) for (x in 0 until width) {
            if (x % 70 in 7..57 && y % 31 < 24 && random.nextInt(5) != 0) red[y * width + x] = 190.toByte()
        }
        check(NativeDiaryPixels.inkRegions(red, background, width) == NativeDiaryPixels.inkRegionsKotlin(red, background, width))
    }
    println("Identical OCR bounds for 120 synthetic crops of varying size.")
    for ((width, height) in listOf(480 to 45, 960 to 85, 1500 to 120)) {
        val red = ByteArray(width * height) { pixel ->
            val drawn = pixel % width % 142 in 5..119 && pixel / width % 37 in 7..32 && random.nextInt(5) != 0
            if (drawn) 175.toByte() else 240.toByte()
        }
        val background = ByteArray(red.size) { 245.toByte() }
        val before = { NativeDiaryPixels.inkRegionsKotlin(red, background, width).hashCode().toLong() }
        val after = { NativeDiaryPixels.inkRegions(red, background, width).hashCode().toLong() }
        check(before() == after())
        repeat(4) { measure(120, before); measure(120, after) }
        val original = mutableListOf<Double>()
        val fused = mutableListOf<Double>()
        repeat(7) {
            if (it % 2 == 0) {
                original += measure(320, before)
                fused += measure(320, after)
            } else {
                fused += measure(320, after)
                original += measure(320, before)
            }
        }
        val baseline = original.sorted()[original.size / 2]
        val native = fused.sorted()[fused.size / 2]
        println(String.format(Locale.ROOT, "OCR %4d×%-3d | original %7.2f µs | fused Rust + JNI %7.2f µs | %.2fx",
            width, height, baseline, native, baseline / native))
    }
}

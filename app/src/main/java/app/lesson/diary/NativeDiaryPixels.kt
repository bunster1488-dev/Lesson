package app.lesson.diary

internal object NativeDiaryPixels {
    internal val available by lazy {
        try {
            System.loadLibrary("lesson_ocr")
            true
        } catch (_: LinkageError) {
            false
        }
    }

    fun normalize(pixels: IntArray): FloatArray = FloatArray(pixels.size).also { values ->
        if (!available || !normalizeNative(pixels, values)) normalizeKotlin(pixels, values)
    }

    fun projectInk(red: ByteArray, background: ByteArray, width: Int, ink: BooleanArray, columns: IntArray) {
        if (!available || !projectInkNative(red, background, width, ink, columns)) {
            projectInkKotlin(red, background, width, ink, columns)
        }
    }

    internal fun normalizeKotlin(pixels: IntArray, values: FloatArray) {
        for (index in pixels.indices) {
            val p = pixels[index]
            val grey = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) / 256f
            values[index] = grey / 127.5f - 1f
        }
    }

    internal fun projectInkKotlin(red: ByteArray, background: ByteArray, width: Int, ink: BooleanArray, columns: IntArray) {
        columns.fill(0)
        var index = 0
        repeat(red.size / width) {
            for (column in 0 until width) {
                val hasInk = (background[index].toInt() and 255) - (red[index].toInt() and 255) >= 10
                ink[index] = hasInk
                if (hasInk) columns[column]++
                index++
            }
        }
    }

    external fun normalizeNative(pixels: IntArray, output: FloatArray): Boolean
    external fun projectInkNative(
        red: ByteArray,
        background: ByteArray,
        width: Int,
        ink: BooleanArray,
        columns: IntArray,
    ): Boolean
}

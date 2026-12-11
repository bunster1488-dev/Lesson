package app.lesson.nativecore

internal object LessonNativeLibrary {
    val available by lazy {
        try {
            System.loadLibrary("lesson_ocr")
            true
        } catch (_: LinkageError) {
            false
        }
    }
}

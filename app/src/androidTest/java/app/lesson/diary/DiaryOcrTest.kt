package app.lesson.diary

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import app.lesson.data.LessonDatabase
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiaryOcrTest {
    @Test fun bothOfflineRecognitionModelsRunOnAndroid() = runBlocking {
        val bitmap = Bitmap.createBitmap(1400, 500, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 82f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        }
        canvas.drawText("Математика 09:00", 40f, 180f, paint)
        canvas.drawText("English 10:15", 40f, 360f, paint)
        val result = DiaryOcr.recognize(InstrumentationRegistry.getInstrumentation().targetContext, bitmap)
        assertFalse("Cyrillic model returned no text lines", result.cyrillic.isEmpty())
        assertFalse("Latin model returned no text lines", result.latin.isEmpty())
        assertFalse("Fused transcript is empty", DiaryOcr.merge(result.cyrillic, result.latin).isBlank())
        bitmap.recycle()
    }

    @Test fun rotatedWeekdayAndPrintedHeadingsGuideOfflineOcr() = runBlocking {
        val bitmap = Bitmap.createBitmap(1560, 800, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 48f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            }
            canvas.drawText("Предмет", 230f, 140f, ink)
            canvas.drawText("Домашнее задание", 630f, 140f, ink)
            canvas.drawText("Оценка", 1240f, 140f, ink)
            canvas.save()
            canvas.translate(140f, 230f)
            canvas.rotate(90f)
            canvas.drawText("Понедельник", 0f, 0f, ink)
            canvas.restore()
            canvas.drawText("1", 160f, 328f, ink)
            canvas.drawText("Математика", 230f, 328f, ink)
            canvas.drawText("Задача 12", 650f, 328f, ink)
            canvas.drawText("5", 1280f, 328f, ink)
            canvas.drawText("2", 160f, 474f, ink)
            val ocr = DiaryOcr.recognize(InstrumentationRegistry.getInstrumentation().targetContext, bitmap)
            val cells = DiaryOcr.choose(ocr.cyrillic, ocr.latin)
            val row = DiaryLayout.rows(cells).singleOrNull()
            assertEquals(DiaryLayout.transcript(cells), 1, row?.weekday)
            assertEquals("Математика", row?.subject)
            assertEquals("5", row?.grade)
            assertEquals("", row?.date)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun evidenceCheckedDiaryProposalsAreSavedAndDeduplicated() = runBlocking {
        val transcript = "Математика Пн 09:00-09:45\nДомашнее задание стр. 5 до 2026-12-01\nОценка 5 2026-11-30"
        fun record(subject: String, evidence: String) = JSONObject().put("subject", subject).put("evidence", evidence).put("confidence", .95)
        val lesson = record("Математика", "Математика Пн 09:00-09:45").put("weekday", 1).put("start", "09:00").put("end", "09:45")
        val homework = record("Математика", "Домашнее задание стр. 5 до 2026-12-01").put("text", "Стр. 5").put("date", "2026-12-01").put("kind", "HOMEWORK").put("importance", 1)
        val grade = record("Математика", "Оценка 5 2026-11-30").put("value", 5).put("max", 10).put("date", "2026-11-30").put("label", "")
        val json = JSONObject().put("lessons", JSONArray().put(lesson)).put("homework", JSONArray().put(homework)).put("grades", JSONArray().put(grade)).toString()
        val plan = DiaryImportPlan.parse(json, transcript)
        assertEquals(3, plan.size)
        val database = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, LessonDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val saved = plan.write(database)
            assertEquals(3, saved.added)
            assertEquals(plan.homework, saved.inserted.homework)
            assertEquals(plan.grades, saved.inserted.grades)
            assertEquals(plan.lessons, saved.inserted.lessons)
            val repeated = plan.write(database)
            assertEquals(0, repeated.added)
            assertEquals(0, repeated.inserted.size)
            assertEquals(3, repeated.duplicates)
            assertEquals(1, database.dao().allSubjects().size)
            assertEquals(1, database.dao().allLessons().size)
            assertEquals(1, database.dao().allHomework().size)
            assertEquals(1, database.dao().allGrades().size)
        } finally { database.close() }
    }
}

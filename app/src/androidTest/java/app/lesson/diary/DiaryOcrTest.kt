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
            assertEquals(3, plan.write(database).added)
            val repeated = plan.write(database)
            assertEquals(0, repeated.added)
            assertEquals(3, repeated.duplicates)
            assertEquals(1, database.dao().allSubjects().size)
            assertEquals(1, database.dao().allLessons().size)
            assertEquals(1, database.dao().allHomework().size)
            assertEquals(1, database.dao().allGrades().size)
        } finally { database.close() }
    }
}

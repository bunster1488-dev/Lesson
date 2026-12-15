package app.lesson.system

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import app.lesson.data.LessonDatabase
import app.lesson.data.LessonEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.Preferences
import app.lesson.ui.SubjectColors
import app.lesson.ui.contrastingAccentText
import app.lesson.ui.lessonAccentSeed
import app.lesson.ui.lessonPrimaryAccent
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class WearScheduleAccentTest {
    @Test fun presetInkIsReadableOnThePhoneAndItsButton() {
        fun contrast(a: Color, b: Color): Float {
            val first = a.luminance() + .05f
            val second = b.luminance() + .05f
            return maxOf(first, second) / minOf(first, second)
        }
        for (dark in listOf(false, true)) {
            val surface = if (dark) Color(0xFF36312D) else Color(0xFFE2D9CF)
            for (index in SubjectColors.indices) {
                val primary = lessonPrimaryAccent(lessonAccentSeed(index, dark), dark)
                assertTrue(contrast(primary, surface) >= 4.5f)
                assertTrue(contrast(primary, contrastingAccentText(primary)) >= 4.5f)
            }
        }
    }

    @Test fun snapshotUsesTheRenderedAccentWithoutRecoloringTheSubject() = runBlocking(Dispatchers.IO) {
        val app: Context = RuntimeEnvironment.getApplication()
        val db = LessonDatabase.get(app)
        db.clearAllTables()
        try {
            val orange = SubjectColors[3].toArgb()
            assertEquals(0xFFFFC78E.toInt(), orange)
            val subject = db.dao().upsertSubject(SubjectEntity(name = "Art", color = orange))
            db.dao().upsertLesson(LessonEntity(subjectId = subject, dayOfWeek = LocalDate.now().dayOfWeek.value,
                startMinute = 480))
            val night = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            })
            val prefs = Preferences(theme = "light", accent = 3, language = "ro", reducedMotion = true)
            suspend fun check(p: Preferences, mode: String, expected: String) {
                val data = JSONObject(WearScheduleSync.snapshot(night, p))
                assertEquals(expected, data.getString("accent"))
                val appearance = data.getJSONObject("appearance")
                assertEquals(mode, appearance.getString("theme"))
                assertEquals("ro", appearance.getString("language"))
                assertTrue(appearance.getBoolean("reducedMotion"))
                val rows = data.getJSONArray("days").getJSONObject(0).getJSONArray("lessons")
                assertEquals("#ffc78e", rows.getJSONObject(0).getString("color"))
            }
            check(prefs, "light", "#a34017")
            check(prefs.copy(theme = "system"), "dark", "#ffae7a")
            check(prefs.copy(theme = "amoled"), "amoled", "#ffae7a")
            check(prefs.copy(accent = 0), "light", "#262628")
            check(prefs.copy(customAccentColor = 0xFF73D7C8.toInt()), "light", "#73d7c8")
        } finally {
            db.clearAllTables()
        }
    }
}

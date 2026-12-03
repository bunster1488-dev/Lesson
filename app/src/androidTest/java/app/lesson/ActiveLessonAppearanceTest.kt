package app.lesson

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDateTime
import kotlin.math.max
import kotlin.math.min

/** Render the actual Planner card with the orange accent that exposed the contrast bug. */
@RunWith(AndroidJUnit4::class)
class ActiveLessonAppearanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun amoledCardStaysGraphiteWithOrangeAccent() = verifyCard("amoled")
    @Test fun lightCardStaysNeutralWithOrangeAccent() = verifyCard("light")

    private fun verifyCard(theme: String) {
        val clock = mutableStateOf(LocalDateTime.of(2026, 12, 3, 12, 24))
        val lesson = LessonEntity(id=1, subjectId=1, dayOfWeek=4, startMinute=735, durationMinutes=45)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("ru")) {
                LessonTheme(Preferences(theme=theme, customAccentColor=0xFFFFAE73.toInt(), reducedMotion=true)) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding()) {
                        PlannerScreen(
                            subjects=listOf(SubjectEntity(id=1, name="Математика")),
                            lessons=listOf(lesson), homework=emptyList(),
                            selectedDate=clock.value.toLocalDate().toEpochDay(), onDate={}, todayMode=false,
                            onAdd={}, onEdit={}, onDelete={}, onToggle={}, clock=clock,
                            quickLessonGestureEnabled=false
                        )
                    }
                }
            }
        }
        val card = compose.onNodeWithTag("active-lesson-card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("СЕЙЧАС УРОК").assertIsDisplayed()
        compose.onNodeWithText("Помощник по уроку").assertIsDisplayed()
        val image = card.captureToImage()
        val pixels = image.toPixelMap()
        val background = pixels[pixels.width/2, 12]
        assertTrue("The lesson card must not use the orange accent as its background",
            max(background.red, max(background.green,background.blue))-
                min(background.red,min(background.green,background.blue)) < .06f)
        assertTrue("AMOLED card must be dark; light card must remain light",
            if(theme=="amoled")background.luminance()<.035f else background.luminance()>.8f)
        var coloured=0; var samples=0
        for(y in 12 until pixels.height-12 step 4) for(x in 12 until pixels.width-12 step 4) {
            val p=pixels[x,y]
            if(max(p.red,max(p.green,p.blue))-min(p.red,min(p.green,p.blue))>.09f)coloured++
            samples++
        }
        assertTrue("Card, progress and action must all remain monochrome",coloured.toFloat()/samples<.01f)
        val text=compose.onNodeWithText("До перемены 36 мин").captureToImage().toPixelMap()
        var glyph=if(theme=="amoled")0f else 1f
        for(y in 0 until text.height) for(x in 0 until text.width) {
            val luminance=text[x,y].luminance()
            glyph=if(theme=="amoled")max(glyph,luminance)else min(glyph,luminance)
        }
        val bg=background.luminance()
        val contrast=(max(glyph,bg)+.05f)/(min(glyph,bg)+.05f)
        assertTrue("Remaining-time text must reach 4.5:1 contrast; got $contrast",contrast>=4.5f)
        val output=File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),"active-lesson-$theme.png")
        output.outputStream().use{image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
    }
}

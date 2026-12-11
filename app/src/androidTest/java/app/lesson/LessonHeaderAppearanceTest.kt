package app.lesson

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonHeader
import app.lesson.ui.LessonTheme
import app.lesson.ui.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonHeaderAppearanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun amoledHeaderIsSolidBlack() = assertSolidHeader("amoled", Color.Black, Color(0xFFFFB080))

    @Test fun lightHeaderUsesTheSolidPageBackground() = assertSolidHeader("light", Color(0xFFFAF7F2), Color(0xFFA04928))

    private fun assertSolidHeader(theme: String, background: Color, marker: Color) {
        compose.setContent {
            LessonTheme(Preferences(theme = theme)) {
                Box(Modifier.fillMaxWidth().testTag("header")) {
                    LessonHeader(title = "Calculator", navigationIcon = {})
                }
            }
        }
        val pixels = compose.onNodeWithTag("header").captureToImage().toPixelMap()
        val expected = background.toArgb()
        for (y in 0 until pixels.height) {
            assertEquals("Header background at row $y", expected, pixels[pixels.width - 8, y].toArgb())
        }
        assertEquals("Header bottom edge", expected, pixels[pixels.width / 2, pixels.height - 1].toArgb())
        assertFalse("The leading margin must be free of decorative ink", (0 until pixels.height).any { y ->
            (0 until pixels.width / 4).any { x -> pixels[x, y].toArgb() == marker.toArgb() }
        })
    }
}

package app.lesson.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun customAccentsKeepSmallTextReadable() {
        val colors = (0..255).map { grey -> Color(grey, grey, grey) } +
            listOf(Color.Red, Color.Green, Color.Blue, Color(0xFF765493), Color(0xFFABA650))

        for (background in colors) {
            val backgroundLight = background.luminance()
            val textLight = contrastingAccentText(background).luminance()
            val contrast = (maxOf(backgroundLight, textLight) + 0.05f) /
                (minOf(backgroundLight, textLight) + 0.05f)
            assertTrue("Contrast on $background was $contrast", contrast >= 4.5f)
        }
    }

    @Test
    fun dateAccentAdaptsToLightAndAmoledSurfaces() {
        val accents = listOf(Color(0xFFFFC78E), Color(0xFFFF8200), Color(0xFF855000), Color.Black, Color.White)
        val surfaces = listOf(Color(0xFFF7F7F8), Color(0xFFFFF3E9), Color.Black, Color(0xFF3B281F))
        for (surface in surfaces) {
            for (accent in accents) {
                for (minimum in listOf(3f, 4.5f)) {
                    val ink = accentAgainst(accent, surface, minimum)
                    val contrast = (maxOf(ink.luminance(), surface.luminance()) + .05f) /
                        (minOf(ink.luminance(), surface.luminance()) + .05f)
                    assertTrue("Contrast for $accent on $surface was $contrast", contrast >= minimum)
                }
            }
        }
    }

    @Test
    fun lightOrangeProducesOrangeInkWhenDarkenedForContrast() {
        val ink = accentAgainst(Color(0xFFFFC78E), Color(0xFFDEDEE2), 4.5f)
        assertTrue("Expected a warm orange ink but got $ink", ink.red - ink.green > .25f && ink.green > ink.blue)
    }

}

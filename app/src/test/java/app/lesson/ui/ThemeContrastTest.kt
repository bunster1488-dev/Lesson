package app.lesson.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test fun plannerMarkersAdaptToTheCurrentSurfaceWithoutRecoloringReadableSubjects() {
        val colors = SubjectColors + listOf(Color.Black, Color.White, Color(0xFF795AB4), Color(0x227A6E5A))
        for (background in listOf(Color(0xFFFAF7F2), Color.Black, Color(0xFFDFEAF8), Color(0xFF36312D))) {
            fun contrast(color: Color) = (maxOf(color.luminance(), background.luminance()) + .05f) /
                (minOf(color.luminance(), background.luminance()) + .05f)
            for (color in colors) {
                val marker = plannerMarkerColor(color.toArgb(), background)
                assertEquals(1f, marker.alpha, 0f)
                assertTrue("Marker $marker on $background", contrast(marker) >= 3f)
                if (color.alpha == 1f && contrast(color) >= 3f) assertEquals(color, marker)
            }
            assertEquals(plannerMarkerColor(SubjectColors.first().toArgb(), background), plannerMarkerColor(null, background))
        }
    }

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

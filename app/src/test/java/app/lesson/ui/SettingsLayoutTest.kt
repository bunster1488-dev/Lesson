package app.lesson.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLayoutTest {
    @Test fun keyboardAddsOnlyTheUncoveredBottomDuringOpenAndClose() {
        val density = Density(2f, 2f)
        for (nav in listOf(0, 48, 96)) {
            val scaffold = WindowInsets(12, 48, 16, nav)
            for (keyboard in listOf(0, 24, 96, 280, 520, 300, 24, 0)) {
                val extra = settingsKeyboardInset(WindowInsets(36, 20, 40, keyboard), scaffold)
                assertEquals(maxOf(nav, keyboard), nav + extra.getBottom(density))
                assertEquals(0, extra.getTop(density))
                assertEquals(0, extra.getLeft(density, LayoutDirection.Ltr))
                assertEquals(0, extra.getRight(density, LayoutDirection.Rtl))
            }
        }
    }

    @Test fun narrowSettingsAndEmbeddedBandCardStackBeforeLabelsAreSqueezed() {
        val page = 320.dp - 20.dp * 2
        val section = page - 16.dp * 2
        val embeddedBand = section - 14.dp * 2
        val directBand = 320.dp - 16.dp * 2 - 14.dp * 2
        assertEquals(2, settingsPairColumns(section, 1f))
        for (width in listOf(section, embeddedBand, directBand)) {
            assertEquals(1, settingsPairColumns(width, 2f))
        }
        assertEquals(2, settingsPairColumns(540.dp, 2f))
    }

    @Test fun searchCanScrollAwayWithAnOpenKeyboardAndPinsAgainWhenItFits() {
        val available = 520.dp
        val keyboard = 300.dp
        assertTrue(settingsPinSearch(available, 2f))
        assertFalse(settingsPinSearch(available - keyboard, 2f))
        assertTrue(settingsPinSearch(available - keyboard, 1f))
        assertFalse(settingsPinSearch(88.dp, 1f))
    }
}

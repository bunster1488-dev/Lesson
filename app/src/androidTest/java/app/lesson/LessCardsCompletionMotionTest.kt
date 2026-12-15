package app.lesson

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.lesscards.LessCardsCompletionMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessCardsCompletionMotionTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var view: View

    private fun show(reduced: Boolean) {
        val confirmed = mutableStateOf(false)
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Box(Modifier.size(32.dp).background(Color.Black).testTag("frame").clickable { confirmed.value = true }) {
                    LessCardsCompletionMark(confirmed.value, reduced, Modifier.testTag("mark"))
                }
            }
        }
        compose.onNodeWithTag("mark", useUnmergedTree = true).assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("frame").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("mark", useUnmergedTree = true).assertHasNoClickAction()
    }

    // Render only the tiny test surface without requesting a separate window redraw.
    private fun ink(): Int = compose.runOnIdle {
        val side = with(compose.density) { 32.dp.roundToPx() }
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val pixels = IntArray(side * side)
        bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        pixels.sumOf { it and 0xff }
    }

    @Test fun confirmedMarkSettlesOnceWithoutMovingItsSlot() {
        show(reduced = false)
        val mark = compose.onNodeWithTag("mark", useUnmergedTree = true)
        val slot = mark.fetchSemanticsNode().boundsInRoot
        compose.mainClock.advanceTimeBy(64)
        val moving = ink()
        compose.mainClock.advanceTimeBy(160)
        val settled = ink()
        assertTrue("The check should appear gradually", moving in 1 until settled)
        assertEquals(slot, mark.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(500)
        assertEquals(settled, ink())
    }

    @Test fun reducedMotionShowsTheCompleteMarkOnTheFirstFrame() {
        show(reduced = true)
        val initial = ink()
        assertTrue(initial > 0)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(initial, ink())
    }
}

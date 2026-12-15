package app.lesson

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * Diagnostic for disposable en-US emulator with fresh app data, at default and 2x font scale.
 * Never auto-scrolls to the answer before collecting evidence of the user-visible state.
 */
@RunWith(AndroidJUnit4::class)
class CalculatorResultVisibilityDiagnosticTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val expected = "0." + "3".repeat(34)
    private val answer = hasText(expected)

    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun correctedResultVisibilityAndClipboard() {
        openCalculator()
        tap(hasContentDescription("Clear"), towardTop = false)
        tap(hasContentDescription("1"), towardTop = false)
        tap(hasContentDescription("÷"), towardTop = true)
        tap(hasContentDescription("0"), towardTop = false)
        tap(hasText("="), towardTop = false)
        val error = hasText("Check the expression and divisors.")
        snapshot("01-invalid-before-return", error)
        reveal(error, towardTop = true)
        compose.onNode(error).assertIsDisplayed()

        tap(hasContentDescription("Delete character"), towardTop = true)
        tap(hasContentDescription("3"), towardTop = false)
        tap(hasText("="), towardTop = false)
        val (visibleBeforeReturn, before) = snapshot("02-answer-before-return", answer)

        reveal(answer, towardTop = true)
        compose.onNode(answer).assertIsDisplayed()
        val (_, after) = snapshot("03-answer-after-return", answer)
        assertLeadingEdge(answer)
        fun horizontalOffset() = generateSequence(compose.onNode(answer, useUnmergedTree = true).fetchSemanticsNode()) { it.parent }
            .mapNotNull { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) }.firstOrNull()
        val axis = horizontalOffset()
        if (axis != null && axis.maxValue() > 0f) {
            val initial = axis.value()
            compose.onNode(answer).performTouchInput { swipeRight() }
            compose.waitForIdle()
            if (horizontalOffset()?.value() == initial) {
                compose.onNode(answer).performTouchInput { swipeLeft() }
                compose.waitForIdle()
            }
            snapshot("04-answer-after-horizontal-swipe", answer)
            assertTrue("Overflow can be inspected by touch", horizontalOffset()?.value()?.let { it != initial } == true)
        }
        tap(hasContentDescription("Copy"), towardTop = true)
        compose.runOnIdle {
            val clipboard = compose.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            assertEquals("$before; $after", expected, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            Log.i(TAG, "clipboardMatches=true length=${expected.length}")
        }
        assertTrue("Answer not displayed immediately; $before; $after; clipboardMatches=true", visibleBeforeReturn)
    }

    @Test fun newNegativeResultStartsWithItsSign() {
        openCalculator()
        tap(hasContentDescription("Clear"), towardTop = false)
        tap(hasContentDescription("−"), towardTop = false)
        tap(hasContentDescription("1"), towardTop = false)
        tap(hasContentDescription("÷"), towardTop = true)
        tap(hasContentDescription("3"), towardTop = false)
        tap(hasText("="), towardTop = false)

        val negative = hasText("-$expected")
        reveal(negative, towardTop = true)
        assertLeadingEdge(negative)
    }

    private fun assertLeadingEdge(matcher: SemanticsMatcher) {
        val node = compose.onNode(matcher, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(
            "Leading digits were clipped: origin=${node.positionInRoot}, visible=${node.boundsInRoot}",
            node.positionInRoot.x >= node.boundsInRoot.left - 1f,
        )
    }

    private fun reveal(matcher: SemanticsMatcher, towardTop: Boolean) {
        repeat(7) {
            if (compose.onNode(matcher).isDisplayed()) return
            compose.onRoot().performTouchInput {
                if (towardTop) swipeDown(startY = height * 0.30f, endY = height * 0.74f)
                else swipeUp(startY = height * 0.74f, endY = height * 0.30f)
            }
        }
        compose.onNode(matcher).assertIsDisplayed()
    }

    private fun tap(matcher: SemanticsMatcher, towardTop: Boolean) {
        reveal(matcher, towardTop)
        compose.onNode(matcher).performTouchInput { click() }
    }

    private fun openCalculator() {
        val guide = compose.onAllNodesWithText("Skip tour")
        val menu = compose.onAllNodesWithContentDescription("Lesson menu")
        compose.waitUntil(10_000) {
            guide.fetchSemanticsNodes().isNotEmpty() || menu.fetchSemanticsNodes().isNotEmpty()
        }
        if (guide.fetchSemanticsNodes().isNotEmpty()) {
            tap(hasText("Skip tour"), towardTop = true)
            compose.waitUntil(10_000) { guide.fetchSemanticsNodes().isEmpty() }
        }
        tap(hasContentDescription("Lesson menu"), towardTop = true)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("lesson_drawer_items").fetchSemanticsNodes().isNotEmpty()
        }
        val calculator = hasText("Calculator")
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(calculator)
        tap(calculator, towardTop = false)
    }

    private fun snapshot(stage: String, matcher: SemanticsMatcher): Pair<Boolean, String> {
        compose.waitForIdle()
        val nodes = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()
        val displayed = compose.onNode(matcher).isDisplayed()
        val viewport = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val window = compose.runOnIdle {
            val activity = compose.activity
            val ime = ViewCompat.getRootWindowInsets(activity.window.decorView)
                ?.isVisible(WindowInsetsCompat.Type.ime())
            val config = activity.resources.configuration
            "ime=$ime fontScale=${config.fontScale} widthDp=${config.screenWidthDp} heightDp=${config.screenHeightDp}"
        }
        val summary = "$stage displayed=$displayed $window viewport=$viewport " +
            "nodes=" + nodes.map { "id=${it.id} clipped=${it.boundsInRoot} origin=${it.positionInRoot} size=${it.size}" }
        Log.i(TAG, summary)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = instrumentation.targetContext.getExternalFilesDir("lesscalc-diagnostic")
        if (root != null) {
            val directory = File(root, instrumentation.targetContext.resources.configuration.fontScale.toString())
            directory.mkdirs()
            File(directory, "$stage.txt").writeText(summary + "\n" + compose.onRoot(useUnmergedTree = true).printToString())
            instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                try { File(directory, "$stage.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                finally { bitmap.recycle() }
            }
        }
        return displayed to summary
    }

    private companion object { const val TAG = "LessCalcVisibilityProbe" }
}

package app.lesson.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.MathSolverDestination
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LessCalcSolverUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun drawsVerifiedFractionSolutionUsingNativeLayout() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        solve("2(x + 3) = 9")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("lesscalc_result").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("lesscalc_result").performScrollTo()
        compose.waitForIdle()
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull(screenshot)
        val file = File(instrumentation.targetContext.cacheDir, "lesscalc-visual.png")
        file.outputStream().use { output -> assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output)) }
        screenshot.recycle()
    }

    @Test fun opensAndScalesStandaloneQuadraticGraph() {
        solve("y = x^2")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("lesscalc_graph").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("lesscalc_graph").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Приблизить").performScrollTo().performClick()
        compose.onNodeWithText("Отдалить").performScrollTo().performClick()
        compose.onNodeWithTag("lesscalc_graph").performScrollTo().assertIsDisplayed()
    }

    private fun solve(expression: String) {
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("ru")) {
                LessonTheme(Preferences(theme = "amoled")) {
                    MathSolverDestination(expression, schoolClass = "8", onBack = {},
                        onManageProvider = {}, onAsk = {}, onOpenStudyPack = {})
                }
            }
        }
        compose.onNodeWithTag("lesscalc_solve").performScrollTo().performClick()
    }

    @Test fun localOcrReportsACroppedPrintedExpressionForReview() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(1200, 560, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 92f }
        canvas.drawText("12 + 34 = 46", 50f, 185f, paint)
        canvas.drawText("Outside crop", 50f, 455f, paint)
        try {
            val draft = MathImageMedia.local(context, bitmap, Rect(0f, 0f, 1f, .48f))
            assertTrue(draft.expression, draft.expression.contains("12") || draft.alternatives.any { "12" in it })
            assertFalse(draft.expression, draft.expression.contains("Outside", ignoreCase = true))
        } finally { bitmap.recycle() }
    }
}

package app.lesson

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDao
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.lesscards.LessCardsRevealInk
import app.lesson.lesscards.LessCardsScreen
import app.lesson.lesscards.rememberLessCardsRevealInk
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalLessonMarkColor
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class LessCardsReviewPresentationTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var host: View

    @Test fun realReviewAt320AndTwoHundredPercent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, LessonDatabase::class.java).build()
        try {
            val dao = database.lessCardsDao()
            val today = LocalDate.now().toEpochDay()
            val question = "Что показывает высота треугольника?"
            val answer = List(12) { "Расстояние от вершины до прямой основания." }.joinToString("\n")
            runBlocking {
                dao.upsertDeck(LessCardsDeckEntity(207, "Геометрия"))
                dao.upsertCard(LessCardsCardEntity(318, 207, question, answer, today))
            }
            val prefs = Preferences(reducedMotion = true)
            compose.setContent {
                host = LocalView.current
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalWords provides Words("ru"), LocalDensity provides Density(density, 2f)) {
                    LessonTheme(prefs) {
                        Box(Modifier.size(width = 320.dp, height = 500.dp).background(MaterialTheme.colorScheme.background)) {
                            LessCardsScreen(dao, prefs, onBack = {})
                        }
                    }
                }
            }
            waitForText("Геометрия")
            compose.onNodeWithText("Геометрия").performClick()
            waitForText("Повторить карточки")
            compose.onNodeWithText("Повторить карточки").performClick()
            assertEquals(1, textLayouts("Повторение").single().lineCount)
            saveFrame("review-question")
            val list = compose.onNodeWithTag("lesscards_review")
            list.performScrollToNode(hasText(question))
            compose.onNodeWithText(question).assertIsDisplayed()
            compose.onNodeWithText(answer).assertDoesNotExist()
            list.performScrollToNode(hasText("Показать ответ"))
            compose.onNodeWithText("Показать ответ").performTouchInput { click() }
            // No test-side scroll to the answer. The beginning is legible
            // after the physical button tap, even though the body is tall.
            compose.onNodeWithText("Ответ").assertIsDisplayed()
            val firstLineHeight = textLayouts(answer).single().getLineBottom(0)
            assertTrue(compose.onNodeWithText(answer).fetchSemanticsNode().boundsInRoot.height >= firstLineHeight)
            saveFrame("review-answer")
            assertRatingTargets("Снова", "Трудно", "Хорошо", "Легко")
            assertReadableInterval("В этой сессии")
            saveFrame("review-ratings")
            list.performScrollToNode(hasText("Хорошо"))
            val good = compose.onNodeWithText("Хорошо")
            good.assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
            waitForText("Повторение завершено")
            compose.onNodeWithText("Повторение завершено").assertIsDisplayed()
            val state = runBlocking { dao.allCards().single() }
            assertEquals(1, state.reviewCount)
            assertEquals(2, state.intervalDays)
            assertEquals(today + 2, state.dueEpochDay)
            saveFrame("review-done")
            compose.onNodeWithText("Готово").performClick()
            waitForText("Геометрия")
        } finally {
            database.close()
        }
    }

    @Test fun longRomanianAndEnglishRatingsFit320AtTwoHundredPercent() {
        val locale = mutableStateOf("ro")
        val db = seeded()
        try {
            showReview(db.lessCardsDao(), locale = { locale.value })
            startReview("Recapitulează fișele scadente")
            assertEquals(1, textLayouts("Recapitulare").single().lineCount)
            pressInReview("Arată răspunsul")
            compose.onNodeWithText("Răspuns").assertIsDisplayed()
            assertRatingTargets("Din nou", "Greu", "Bine", "Ușor")
            assertReadableInterval("În această sesiune")
            compose.runOnIdle { locale.value = "en" }
            assertEquals(1, textLayouts("Review").single().lineCount)
            assertRatingTargets("Again", "Hard", "Good", "Easy")
            assertReadableInterval("This session")
        } finally {
            db.close()
        }
    }

    @Test fun roomCanEmitNextCardBeforeReceiptButTheFirstAnswerRemainsInPlace() {
        val db = seeded(second = true)
        val gate = CompletableDeferred<Unit>()
        try {
            val dao = ControlledRatingDao(db.lessCardsDao(), afterWrite = { gate.await() })
            showReview(dao)
            startReview("Review due cards")
            pressInReview("Show answer")
            pressInReview("Good")
            waitForText("Saving review…")
            compose.waitUntil(10_000) { runBlocking { db.lessCardsDao().allCards().first().reviewCount == 1L } }
            compose.waitForIdle()
            review().performScrollToNode(hasText("Triangle"))
            compose.onNodeWithText("Triangle").assertIsDisplayed()
            compose.onNodeWithText("Circle").assertDoesNotExist()
            compose.onNodeWithText("Show answer").assertDoesNotExist()
            gate.complete(Unit)
            waitForText("Circle")
            assertEquals(1, dao.calls.get())
            compose.onNodeWithText("Review complete").assertDoesNotExist()
            compose.onNodeWithText("Show answer").assertIsDisplayed()
        } finally {
            gate.complete(Unit)
            db.close()
        }
    }

    @Test fun oneWriteInFlightCannotCelebrateOrDoubleRateBeforeCommitReceipt() {
        val db = seeded()
        val gate = CompletableDeferred<Unit>()
        try {
            val dao = ControlledRatingDao(db.lessCardsDao(), afterWrite = { gate.await() })
            showReview(dao)
            startReview("Review due cards")
            pressInReview("Show answer")
            review().performScrollToNode(hasText("Good"))
            compose.onNode(hasText("Good") and hasClickAction()).performTouchInput {
                click()
                click()
            }
            waitForText("Saving review…")
            compose.onNodeWithText("Review complete").assertDoesNotExist()
            assertEquals(1, dao.calls.get())
            assertEquals(1, runBlocking { db.lessCardsDao().allCards().single().reviewCount })
            gate.complete(Unit)
            waitForText("Review complete")
            assertEquals(1, dao.calls.get())
        } finally {
            gate.complete(Unit)
            db.close()
        }
    }

    @Test fun failedWriteKeepsAnswerAndExplicitRetryRecordsOneRealReview() {
        val db = seeded()
        try {
            val dao = ControlledRatingDao(db.lessCardsDao(), rejectFirst = true)
            showReview(dao)
            startReview("Review due cards")
            pressInReview("Show answer")
            pressInReview("Good")
            waitForText(Words("en").error)
            compose.onNodeWithText("Review complete").assertDoesNotExist()
            compose.onNodeWithText("Show answer").assertDoesNotExist()
            assertEquals(0, runBlocking { db.lessCardsDao().allCards().single().reviewCount })
            pressInReview("Good")
            waitForText("Review complete")
            assertEquals(2, dao.calls.get())
            assertEquals(1, runBlocking { db.lessCardsDao().allCards().single().reviewCount })
        } finally {
            db.close()
        }
    }

    @Test fun restoredAnswerRemainsDisclosedButInterruptedWriteNeverReplays() {
        val db = seeded()
        val gate = CompletableDeferred<Unit>()
        try {
            val restoration = StateRestorationTester(compose)
            val dao = ControlledRatingDao(db.lessCardsDao(), afterWrite = { gate.await() })
            showReview(dao, restore = restoration)
            startReview("Review due cards")
            pressInReview("Show answer")
            restoration.emulateSavedInstanceStateRestore()
            waitForText("Answer")
            compose.onNodeWithText("Show answer").assertDoesNotExist()
            pressInReview("Good")
            waitForText("Saving review…")
            restoration.emulateSavedInstanceStateRestore()
            waitForText("Review status unknown")
            compose.onNodeWithText("Review complete").assertDoesNotExist()
            assertEquals(1, dao.calls.get())
            assertEquals(1, runBlocking { db.lessCardsDao().allCards().single().reviewCount })
            compose.onNodeWithText("Return to deck").performClick()
            // The real DAO shows it is no longer due, not an invented receipt.
            waitForText("Review due cards")
            compose.onNode(hasText("Review due cards") and hasClickAction()).assertIsNotEnabled()
        } finally {
            gate.complete(Unit)
            db.close()
        }
    }

    @Test fun againRequeuesWithoutEverCallingItCompleteAndSecondRatingIsExplicit() {
        val db = seeded()
        try {
            val dao = ControlledRatingDao(db.lessCardsDao())
            showReview(dao)
            startReview("Review due cards")
            pressInReview("Show answer")
            pressInReview("Again")
            waitForText("Show answer")
            compose.onNodeWithText("Review complete").assertDoesNotExist()
            assertEquals(1, dao.calls.get())
            assertEquals(LocalDate.now().toEpochDay(), runBlocking { db.lessCardsDao().allCards().single().dueEpochDay })
            pressInReview("Show answer")
            pressInReview("Good")
            waitForText("Review complete")
            assertEquals(2, dao.calls.get())
            assertEquals(2, runBlocking { db.lessCardsDao().allCards().single().reviewCount })
        } finally {
            db.close()
        }
    }

    @Test fun answerInkMovesOnlyInItsOwnSlotAndSettlesOnce() {
        showInk(false)
        val mark = compose.onNodeWithTag("answer-ink", useUnmergedTree = true)
        val slot = mark.fetchSemanticsNode().boundsInRoot
        val initial = ink()
        compose.mainClock.advanceTimeBy(208)
        val settled = ink()
        assertTrue(initial in 1 until settled)
        assertEquals(slot, mark.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(400)
        assertEquals(settled, ink())
    }

    @Test fun reducedMotionShowsTheWholeAnswerAccentImmediately() {
        showInk(true)
        val initial = ink()
        assertTrue(initial > 0)
        compose.mainClock.advanceTimeBy(208)
        assertEquals(initial, ink())
    }

    private fun showInk(reduced: Boolean) {
        val shown = mutableStateOf(false)
        compose.setContent {
            host = LocalView.current
            CompositionLocalProvider(LocalLessonMarkColor provides Color.White) {
                Box(Modifier.size(32.dp).background(Color.Black).testTag("trigger").clickable { shown.value = true }) {
                    if (shown.value) {
                        LessCardsRevealInk(rememberLessCardsRevealInk(animate = true, reducedMotion = reduced),
                            modifier = Modifier.testTag("answer-ink"))
                    }
                }
            }
        }
        compose.onNodeWithTag("answer-ink", useUnmergedTree = true).assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("trigger").performClick()
        compose.mainClock.advanceTimeByFrame()
    }

    private fun ink(): Int = compose.runOnIdle {
        val side = with(compose.density) { 32.dp.roundToPx() }
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        host.draw(AndroidCanvas(bitmap))
        val pixels = IntArray(side * side)
        bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        pixels.sumOf { it and 0xff }
    }

    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun seeded(second: Boolean = false): LessonDatabase {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            LessonDatabase::class.java).build()
        runBlocking {
            db.lessCardsDao().upsertDeck(LessCardsDeckEntity(521, "Geometry"))
            db.lessCardsDao().upsertCard(LessCardsCardEntity(928, 521, "Triangle", "Base times height divided by two.",
                LocalDate.now().toEpochDay()))
            if (second) db.lessCardsDao().upsertCard(LessCardsCardEntity(929, 521, "Circle", "Pi times radius squared.",
                LocalDate.now().toEpochDay()))
        }
        return db
    }

    private fun showReview(dao: LessCardsDao, locale: () -> String = { "en" }, restore: StateRestorationTester? = null) {
        val prefs = Preferences(reducedMotion = true)
        val content: @androidx.compose.runtime.Composable () -> Unit = {
            host = LocalView.current
            CompositionLocalProvider(LocalWords provides Words(locale()),
                LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                LessonTheme(prefs) {
                    Box(Modifier.size(width = 320.dp, height = 500.dp).background(MaterialTheme.colorScheme.background)) {
                        LessCardsScreen(dao, prefs, onBack = {})
                    }
                }
            }
        }
        if (restore != null) restore.setContent(content) else compose.setContent(content)
    }

    private fun startReview(label: String) {
        waitForText("Geometry")
        compose.onNodeWithText("Geometry").performClick()
        waitForText(label)
        compose.onNodeWithText(label).performClick()
    }

    private fun review() = compose.onNodeWithTag("lesscards_review")

    private fun pressInReview(label: String) {
        review().performScrollToNode(hasText(label))
        compose.onNode(hasText(label) and hasClickAction()).performTouchInput { click() }
    }

    private fun assertRatingTargets(vararg labels: String) {
        for (label in labels) {
            review().performScrollToNode(hasText(label))
            val bounds = compose.onNode(hasText(label) and hasClickAction()).assertIsDisplayed().assertIsEnabled()
                .fetchSemanticsNode().boundsInRoot
            with(compose.density) {
                assertTrue("$label touch bounds: $bounds", bounds.width >= 48.dp.toPx() && bounds.height >= 48.dp.toPx())
            }
            assertUnclippedText(label)
        }
    }

    private fun assertReadableInterval(label: String) {
        review().performScrollToNode(hasText(label))
        compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
        assertUnclippedText(label)
    }

    private fun assertUnclippedText(label: String) {
        val layouts = textLayouts(label)
        assertTrue("$label is clipped", layouts.isNotEmpty() && layouts.all {
            !it.hasVisualOverflow && (0 until it.lineCount).none(it::isLineEllipsized)
        })
    }

    private fun textLayouts(label: String): List<TextLayoutResult> = mutableListOf<TextLayoutResult>().also { layouts ->
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    }

    private fun saveFrame(name: String) {
        val folder = System.getenv("LESSCARDS_SCREENSHOTS")?.takeIf(String::isNotBlank) ?: return
        val bitmap = compose.runOnIdle {
            Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also {
                host.draw(AndroidCanvas(it))
            }
        }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private class ControlledRatingDao(
        private val actual: LessCardsDao,
        private val rejectFirst: Boolean = false,
        private val afterWrite: suspend () -> Unit = {},
    ) : LessCardsDao by actual {
        val calls = AtomicInteger()
        override suspend fun recordReview(id: Long, reviewDay: Long, nextDay: Long, interval: Int,
            stability: Double, difficulty: Double, lapseCount: Long, expectedReviews: Long): Int {
            if (calls.incrementAndGet() == 1 && rejectFirst) return 0
            val receipt = actual.recordReview(id, reviewDay, nextDay, interval, stability, difficulty, lapseCount, expectedReviews)
            afterWrite()
            return receipt
        }
    }
}

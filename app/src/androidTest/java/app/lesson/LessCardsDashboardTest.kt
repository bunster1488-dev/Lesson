package app.lesson

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LessCardsDashboardTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun deckProgressAndReviewRatingStayClearAndPersist() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = LessonDatabase.get(context)
        val dao = database.lessCardsDao()
        val today = LocalDate.now().toEpochDay()
        val deckName = "Biology " + UUID.randomUUID().toString().take(8)
        val deck = runBlocking { dao.upsertDeck(LessCardsDeckEntity(name = deckName)) }
        try {
            val card = runBlocking {
                dao.upsertCard(LessCardsCardEntity(
                    deckId = deck, front = "What powers a cell?", back = "Mitochondria", dueEpochDay = today,
                ))
            }

            compose.waitForIdle()
            compose.onNodeWithContentDescription("Lesson menu").performClick()
            compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("LessCards"))
            compose.onNodeWithText("LessCards").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText(deckName).fetchSemanticsNodes().size == 1 }
            compose.onNodeWithText(deckName).assertIsDisplayed().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("1 card in this deck").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("1 card in this deck").assertIsDisplayed()
            compose.onNodeWithText("Review due cards").assertIsDisplayed().performClick()
            compose.onNodeWithText("What powers a cell?").assertIsDisplayed()
            compose.onNodeWithText("Show answer").performClick()
            compose.onNodeWithText("Mitochondria").assertIsDisplayed()
            compose.onNodeWithText("Good").performClick()
            compose.onNodeWithText("Review complete").assertIsDisplayed()

            val saved = runBlocking { dao.allCards().single { it.deckId == deck } }
            assertEquals(card, saved.id)
            assertEquals(2, saved.intervalDays)
            assertEquals(today + 2, saved.dueEpochDay)
            assertEquals(1, saved.reviewCount)
        } finally {
            // Only our auto-generated deck owns the fixture. Room cascades its single card.
            runBlocking { dao.deleteDeck(deck) }
        }
    }
}

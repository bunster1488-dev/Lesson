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
import androidx.room.Room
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
        runBlocking {
            dao.clearCards()
            dao.clearDecks()
            dao.upsertDeck(LessCardsDeckEntity(1, "Biology"))
            dao.upsertCard(LessCardsCardEntity(1, 1, "What powers a cell?", "Mitochondria", today))
        }

        compose.waitForIdle()
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("LessCards"))
        compose.onNodeWithText("LessCards").performClick()
        compose.onNodeWithText("Biology").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("1 card in this deck").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("1 card in this deck").assertIsDisplayed()
        compose.onNodeWithText("Review due cards").assertIsDisplayed().performClick()
        compose.onNodeWithText("What powers a cell?").assertIsDisplayed()
        compose.onNodeWithText("Show answer").performClick()
        compose.onNodeWithText("Mitochondria").assertIsDisplayed()
        compose.onNodeWithText("Good").performClick()
        compose.onNodeWithText("Review complete").assertIsDisplayed()

        val saved = runBlocking { dao.allCards().single() }
        assertEquals(2, saved.intervalDays)
        assertEquals(today + 2, saved.dueEpochDay)
        assertEquals(1, saved.reviewCount)
    }
}

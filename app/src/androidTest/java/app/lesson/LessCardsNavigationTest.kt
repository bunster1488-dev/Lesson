package app.lesson

import android.Manifest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsSelected
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import app.lesson.lesscards.LessCardsCardEntity
import app.lesson.lesscards.LessCardsDeckEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LessCardsNavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun mainMenuOpensLessCards() {
        // Other instrumentation cases can leave real decks in the shared app
        // database. Own this fixture instead of relying on the empty-state copy.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = LessonDatabase.get(context).lessCardsDao()
        val suffix = UUID.randomUUID().toString().take(8)
        val name = "QA Deck $suffix"
        val question = "QA prompt $suffix"
        val answer = "QA answer $suffix"
        val today = LocalDate.now()
        val deckId = runBlocking { dao.upsertDeck(LessCardsDeckEntity(name = name)) }
        try {
            val cardId = runBlocking {
                dao.upsertCard(LessCardsCardEntity(deckId = deckId, front = question, back = answer,
                    dueEpochDay = today.minusDays(1).toEpochDay()))
            }
            val menu = hasContentDescription("Lesson menu") or hasContentDescription("Меню Lesson") or
                hasContentDescription("Meniu Lesson")
            waitFor(menu)
            compose.onNode(menu and hasClickAction()).assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("LessCards"))
            compose.onNode(hasText("LessCards") and hasClickAction()).assertIsDisplayed().performTouchInput { click() }
            waitFor(hasText("LessCards") and heading)

            val deckList = hasScrollAction() and hasAnyDescendant(localized("Decks", "Колоды", "Seturi"))
            waitFor(deckList)
            compose.onNode(deckList).performScrollToNode(hasText(name))
            compose.onNode(hasText(name) and hasClickAction()).assertIsDisplayed().performTouchInput { click() }
            waitFor(hasText(name) and heading)
            val review = localized("Review due cards", "Повторить карточки", "Recapitulează fișele scadente")
            compose.onNode(review and hasClickAction()).assertIsDisplayed().performTouchInput { click() }
            waitFor(hasTestTag("lesscards_review"))

            val content = compose.onNodeWithTag("lesscards_review")
            content.performScrollToNode(hasText(question))
            compose.onNodeWithText(question).assertIsDisplayed()
            compose.onNodeWithText(answer).assertDoesNotExist()
            val reveal = localized("Show answer", "Показать ответ", "Arată răspunsul")
            content.performScrollToNode(reveal)
            compose.onNode(reveal and hasClickAction()).performTouchInput { click() }
            compose.onNodeWithText(answer).assertIsDisplayed()
            val rate = localized("Good", "Хорошо", "Bine")
            content.performScrollToNode(rate)
            compose.onNode(rate and hasClickAction()).performTouchInput { click() }
            waitFor(localized("Review complete", "Повторение завершено", "Recapitulare încheiată"))

            val saved = runBlocking { requireNotNull(dao.cardForContext(cardId)) }
            assertEquals(1L, saved.reviewCount)
            assertTrue(saved.dueEpochDay > today.toEpochDay())
            val done = localized("Done", "Готово", "Gata")
            content.performScrollToNode(done)
            compose.onNode(done and hasClickAction()).performTouchInput { click() }
            waitFor(hasText(name) and heading)
            compose.onNode(review and hasClickAction()).assertIsNotEnabled()
        } finally {
            runBlocking { dao.deleteDeck(deckId) }
        }
    }

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun localized(en: String, ru: String, ro: String) = hasText(en) or hasText(ru) or hasText(ro)

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(10_000) {
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun switchingTodayPlannerAndProgressDoesNotReuseSaveableStateKey() {
        compose.onNodeWithContentDescription("Planner").performClick().assertIsSelected()
        compose.onNodeWithText("Planner").assertIsDisplayed()
        compose.onNodeWithContentDescription("Progress").performClick().assertIsSelected()
        compose.onNodeWithText("Progress").assertIsDisplayed()
        compose.onNodeWithContentDescription("Today").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Today").assertIsDisplayed()
    }
}

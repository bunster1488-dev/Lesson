package app.lesson

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsSelected
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.LessonDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessCardsNavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun mainMenuOpensLessCards() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = LessonDatabase.get(context).lessCardsDao()
        assertTrue("The empty-state journey requires a fresh fixture", runBlocking { dao.allDecks().isEmpty() })
        compose.onNodeWithContentDescription("Lesson menu").performClick()
        compose.onNodeWithTag("lesson_drawer_items").performScrollToNode(hasText("LessCards"))
        compose.onNodeWithText("LessCards").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Create your first deck").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("LessCards").assertIsDisplayed()
        compose.onNodeWithText("Cards for review").assertIsDisplayed()
        compose.onNodeWithText("Create your first deck").assertIsDisplayed()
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

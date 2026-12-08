package app.lesson

import android.Manifest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProgressEmptyStateTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules = RuleChain.outerRule(
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    ).around(compose)

    @Test fun progressWithNoSubjectsDirectsToSubjectSetup() {
        compose.onNodeWithContentDescription("Progress").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Start tracking your progress").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Start tracking your progress").assertIsDisplayed()
        compose.onNodeWithText("Add first subject").assertIsDisplayed()
        compose.onAllNodesWithText("Date range").assertCountEquals(0)

        compose.onNodeWithText("Add first subject").performClick()
        compose.onNodeWithText("Subject").assertIsDisplayed()
    }
}

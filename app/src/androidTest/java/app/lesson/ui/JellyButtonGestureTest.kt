package app.lesson.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class JellyButtonGestureTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun dragStartingOnButtonDoesNotScrollOrClick() {
        val scroll = ScrollState(initial = 40)
        var clicks = 0
        compose.setContent {
            MaterialTheme {
                Column(Modifier.size(240.dp, 300.dp).testTag("scroll").verticalScroll(scroll)) {
                    Spacer(Modifier.height(64.dp))
                    LessonButton(
                        onClick = { clicks++ },
                        modifier = Modifier.testTag("jelly"),
                    ) { Text("Lesson") }
                    Spacer(Modifier.fillMaxWidth().height(480.dp))
                }
            }
        }

        val jelly = compose.onNodeWithTag("jelly")
        for (direction in listOf(-1f, 1f)) {
            jelly.performTouchInput {
                down(center)
                moveBy(Offset(0f, direction * center.y * 1.5f))
                moveBy(Offset(0f, direction * center.y))
                up()
            }
            compose.runOnIdle {
                assertEquals(40, scroll.value)
                assertEquals(0, clicks)
            }
        }

        jelly.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
        compose.onNodeWithTag("scroll").performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(scroll.value > 40) }
    }
}

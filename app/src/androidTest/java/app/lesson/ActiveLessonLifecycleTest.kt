package app.lesson

import android.os.SystemClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.LessonEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActiveLessonLifecycleTest {
    @get:Rule val compose = createComposeRule()

    @Test fun timerFreezesBelowStartedAndAccountsForTimeAwayOnResume() {
        val owner = compose.runOnUiThread {
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }.apply { lifecycle.currentState = Lifecycle.State.STARTED }
        }
        val monday = LocalDate.of(2026, 12, 7)
        val clock = mutableStateOf(monday.atTime(9, 15))
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalWords provides Words("en")) {
                LessonTheme(Preferences(reducedMotion = true)) {
                    PlannerScreen(
                        subjects = listOf(SubjectEntity(1, "Math")),
                        lessons = listOf(LessonEntity(11, 1, 1, 540, 45)),
                        homework = emptyList(), selectedDate = monday.toEpochDay(), onDate = {},
                        todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                    )
                }
            }
        }
        fun spokenTime() = compose.onNode(hasContentDescription("Time remaining", substring = true))
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        val stopped = spokenTime()
        // Cross one real timer boundary on Android (or advance Robolectric's paused clock).
        // Advancing only Compose time would never exercise the elapsedRealtime calculation.
        SystemClock.sleep(1_150L)
        compose.mainClock.advanceTimeBy(1_150L)
        assertEquals(stopped, spokenTime())
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        assertNotEquals(stopped, spokenTime())
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.DESTROYED }
    }
}

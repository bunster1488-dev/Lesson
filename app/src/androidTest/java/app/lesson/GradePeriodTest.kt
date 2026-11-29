package app.lesson

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.data.GradeEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.ProgressScreen
import app.lesson.ui.Words
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class GradePeriodTest {
    @get:Rule val compose = createComposeRule()

    @Test fun journalShowsBothAveragesAndOpensDateRangePicker() {
        val date = LocalDate.of(2026, 11, 29).toEpochDay()
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    ProgressScreen(
                        subjects = listOf(SubjectEntity(1, "Mathematics")),
                        grades = listOf(
                            GradeEntity(1, 1, 4.0, 5.0, 3.0, date),
                            GradeEntity(2, 1, 1.0, 5.0, 1.0, date - 7)
                        ),
                        onAdd = {}, onEdit = {}, onDelete = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Weighted average").assertIsDisplayed()
        compose.onNodeWithText("Simple average · 50%").assertIsDisplayed()
        compose.onNodeWithText("Date range").performClick()
        compose.onNodeWithText("Apply").assertIsDisplayed().assertIsNotEnabled()
    }
}

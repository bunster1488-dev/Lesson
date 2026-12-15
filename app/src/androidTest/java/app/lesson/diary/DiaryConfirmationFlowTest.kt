package app.lesson.diary

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiaryConfirmationFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun missingSubjectRequiresTimetableMatchAndOnlyConfirmedHomeworkLeavesTheDialog() {
        val day = LocalDate.of(2026, 12, 7)
        val scan = DiaryLayout.delimitedRows("Понедельник $day\n№ | Предмет | ДЗ | Оценка\n1 | | Страница 35 | 9").single()
        val linked = reconcileDiarySubject(scan, day) { date, slot ->
            "Биология".takeIf { date == day && slot == 1 }
        }
        val draft = DiaryDraft.fromRows(listOf(linked), hasSchedule = true,
            gradeScale = 10, knownSubjectNames = setOf("Биология"))
        val submitted = mutableListOf<DiaryImportPlan>()
        var open by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("ru")) {
                LessonTheme(Preferences()) {
                    if (open) DiaryDraftDialog(draft, busy = false,
                        onClose = { open = false },
                        onSave = { plan, _ -> submitted += plan; open = false },
                    )
                }
            }
        }

        compose.onNodeWithText("Добавить 2").assertIsEnabled()
        compose.onNodeWithTag("diary-match-timetable").performClick()
        compose.onNodeWithText("Добавить 0").assertIsNotEnabled()
        compose.onNodeWithTag("diary-match-timetable").performClick()
        compose.onNodeWithText("Добавить 2").assertIsEnabled()
        compose.onNodeWithText("Отмена").performClick()
        compose.onNodeWithText("Черновик дневника").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(submitted.isEmpty())
            open = true
        }

        compose.onNodeWithTag("diary-include-grade").performClick()
        compose.onNodeWithText("Добавить 1").assertIsEnabled().performClick()
        compose.runOnIdle {
            val saved = submitted.single()
            assertEquals(1, saved.size)
            val assignment = saved.homework.single()
            assertEquals("Биология", assignment.subject)
            assertEquals("Страница 35", assignment.text)
            assertEquals(day.toEpochDay(), assignment.dueDay)
        }
    }
}

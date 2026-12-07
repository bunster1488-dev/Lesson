package app.lesson.diary

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiaryReviewUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun bilingualTemplateShowsOnlyTheFilledEntryInTheDraftAndReceipt() {
        val headings = "№ | Предмет / Disciplina | Домашнее задание / Temă pentru acasă | Оценка / Notă | Подпись / Semnătura"
        val rows = DiaryLayout.delimitedRows("Вторник / Marți 2026-12-08\n$headings\n1 | Химия | Задача 5 | |")
        val draft = DiaryDraft.fromRows(rows, hasSchedule = true, gradeScale = 10)
        compose.setContent {
            var saved by remember { mutableStateOf<DiaryImportPlan?>(null) }
            CompositionLocalProvider(LocalWords provides Words("ru")) {
                LessonTheme(Preferences()) {
                    val receipt = saved
                    if (receipt == null) DiaryDraftDialog(draft, busy = false, onClose = {}, onSave = { plan, _ -> saved = plan })
                    else DiaryReceiptDialog(receipt, onClose = {})
                }
            }
        }

        fun assertOnlyAssignment() {
            compose.onNodeWithText("Химия").assertIsDisplayed()
            compose.onAllNodesWithText("Задача 5").assertCountEquals(1)
            for (caption in listOf("Предмет", "Disciplina", "Домашнее задание", "Temă pentru acasă", "Оценка", "Notă", "Подпись", "Semnătura")) {
                compose.onNodeWithText(caption, substring = true).assertDoesNotExist()
            }
        }

        compose.onNodeWithText("Черновик дневника").assertIsDisplayed()
        assertOnlyAssignment()
        compose.onNodeWithText("8 дек", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Урок 1", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Добавить 1").performClick()
        compose.onNodeWithText("Добавлено из дневника").assertIsDisplayed()
        assertOnlyAssignment()
    }
}

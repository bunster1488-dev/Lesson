package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.data.SubjectEntity
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class SmartTodayUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun startsLocalRecommendationAndPersistsExplicitHomeworkCompletion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = LessonDatabase.get(context).dao()
        val store = SmartTodayStore(context)
        val before = runBlocking { store.load() }
        val id = System.currentTimeMillis()
        val subject = SubjectEntity(id, "Smart Today test algebra")
        val task = HomeworkEntity(id, id, "Solve x + 3 = 7", LocalDate.now().toEpochDay())
        runBlocking { dao.upsertSubject(subject); dao.upsertHomework(task) }
        lateinit var vm: SmartTodayViewModel
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        val model: SmartTodayViewModel = viewModel()
                        SideEffect { vm = model }
                        var open by remember { mutableStateOf(false) }
                        if (open) SmartTodayScreen(model, onBack = { open = false }, onManageProvider = {})
                        else SmartTodayCard(model) { open = true }
                    }
                }
            }
            compose.waitUntil(10_000) { vm.state.value.ready }
            compose.runOnIdle {
                vm.finish()
                vm.show()
                vm.setOptions(SmartOptions(5, id))
            }
            compose.waitUntil(10_000) { vm.state.value.plan?.steps?.singleOrNull()?.targetId == "homework:$id" }
            compose.onNodeWithTag("smart-today-open").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("smart-today-homework-done").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("smart-today-homework-done").performScrollTo().performClick()
            compose.waitUntil(10_000) { vm.state.value.run?.finished == true }
            compose.waitUntil(10_000) { runBlocking {
                dao.homeworkForContext(id)?.completed == true &&
                    store.load().history.any { it.plan.steps.any { step -> step.targetId == "homework:$id" } &&
                        it.finished && it.outcomes == listOf(SmartOutcome.DONE) }
            } }
        } finally {
            runBlocking {
                dao.homeworkForContext(id)?.let { dao.deleteHomework(it) }
                dao.deleteSubject(subject)
                store.save(before, before.plan)
            }
        }
    }
}

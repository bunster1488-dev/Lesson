package app.lesson.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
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
                compose.onAllNodesWithTag("smart-today-session-details").fetchSemanticsNodes().isNotEmpty()
            }
            openSessionTasks()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("smart-today-homework-done").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("smart-today-pause").performScrollTo().performClick()
            compose.waitUntil(10_000) { vm.state.value.run?.timingStatus == SmartTimingStatus.PAUSED }
            compose.onNodeWithTag("smart-today-homework-done").assertIsNotEnabled()
            compose.onNodeWithTag("smart-today-resume").performScrollTo().performClick()
            compose.waitUntil(10_000) { vm.state.value.run?.timingStatus == SmartTimingStatus.ACTIVE }
            if (compose.onAllNodesWithTag("smart-today-session-details").fetchSemanticsNodes().isNotEmpty()) openSessionTasks()
            compose.onNodeWithTag("smart-today-homework-done").performScrollTo().performClick()
            compose.waitUntil(10_000) { vm.state.value.run?.finished == true }
            compose.waitUntil(10_000) { runBlocking {
                dao.homeworkForContext(id)?.completed == true &&
                    store.load().history.any { it.plan.steps.any { step -> step.targetId == "homework:$id" } &&
                        it.finished && it.outcomes == listOf(SmartOutcome.DONE) &&
                        it.timing?.intervals?.map { interval -> interval.kind } ==
                        listOf(SmartIntervalKind.ACTIVE, SmartIntervalKind.BREAK, SmartIntervalKind.ACTIVE) }
            } }
            compose.onNodeWithTag("smart-today-report-details").performScrollTo().performClick()
            compose.onNodeWithTag("smart-today-correct-time-0").performScrollTo().performClick()
            compose.onNodeWithTag("smart-today-edit-minutes").performTextInput("3")
            compose.onNodeWithTag("smart-today-save-minutes").performClick()
            compose.waitUntil(10_000) {
                runBlocking { store.load().run?.timing?.activeMillis(0) == 180_000L }
            }
        } finally {
            runBlocking {
                dao.homeworkForContext(id)?.let { dao.deleteHomework(it) }
                dao.deleteSubject(subject)
                store.save(before, before.plan)
            }
        }
    }

    @Test fun finishesFromTheTutorWhileAReplyIsInFlight() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = LessonDatabase.get(context).dao()
        val store = SmartTodayStore(context)
        val chats = LessonChatStore(context)
        val before = runBlocking { store.load() }
        val beforeChats = runBlocking { chats.snapshot() }
        val id = System.currentTimeMillis()
        val subject = SubjectEntity(id, "Finish preparation test")
        val task = HomeworkEntity(id, id, "Review negative fractions", LocalDate.now().toEpochDay())
        val provider = "Finish preparation test"
        val modelName = "hold-reply"
        val question = "Why is the product of two negative fractions positive?"
        lateinit var model: SmartTodayViewModel
        lateinit var chatModel: AiViewModel
        try {
            runBlocking {
                store.save(SmartTodayState(options = SmartOptions(5, id)), null)
                dao.upsertSubject(subject)
                dao.upsertHomework(task)
            }
            // Keep the HTTPS handshake open until after the session has finished.
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 10_000
                RemoteAiConfigStore.saveNamed(context, provider,
                    "https://127.0.0.1:${server.localPort}/v1", modelName, "fixture-only")
                compose.setContent {
                    CompositionLocalProvider(LocalWords provides Words("en")) {
                        LessonTheme(Preferences(reducedMotion = true)) {
                            val vm: SmartTodayViewModel = viewModel()
                            val chat: AiViewModel = viewModel(key = LESSON_CHAT_AI_KEY)
                            SideEffect { model = vm; chatModel = chat }
                            SmartTodayScreen(vm, onBack = {}, onManageProvider = {})
                        }
                    }
                }
                compose.waitUntil(10_000) { model.state.value.plan?.steps?.singleOrNull()?.targetId == "homework:$id" }
                compose.onNodeWithTag("smart-today-start").performClick()
                compose.waitUntil(10_000) { model.state.value.run?.timingStatus == SmartTimingStatus.ACTIVE }
                val run = requireNotNull(model.state.value.run)
                val chatId = smartTodayChatId(run.startedAt, run.position)
                compose.onNodeWithContentDescription("Chat options").performClick()
                compose.onNodeWithTag("smart-today-chat-model").performClick()
                compose.onNodeWithText("$provider · $modelName").performClick()
                compose.onNodeWithTag("lesson-chat-input").performClick().performTextInput(question)
                compose.onNodeWithContentDescription("Send").performClick()
                compose.onNodeWithText("Allow").performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithContentDescription("Stop").fetchSemanticsNodes().isNotEmpty()
                }
                server.accept().use {
                    val finish = compose.onNodeWithTag("smart-today-finish")
                    finish.assertIsDisplayed().performClick()
                    compose.onNodeWithText("Cancel").performClick()
                    compose.onNodeWithContentDescription("Stop").assertIsDisplayed()
                    compose.runOnIdle {
                        chatModel.cancelChatReply("another-chat")
                        assertTrue(chatModel.state.value.busy)
                        assertFalse(chatModel.state.value.stopping)
                        assertFalse(requireNotNull(model.state.value.run).finished)
                    }
                    finish.performClick()
                    compose.onNodeWithTag("smart-today-confirm-finish").performClick()
                    compose.onNodeWithText("Session results").assertIsDisplayed()
                    assertTrue(requireNotNull(model.state.value.run).finished)
                }
                compose.waitUntil(10_000) {
                    runBlocking {
                        chats.chats.first().firstOrNull { it.id == chatId }?.turns
                            ?.any { it.question == question && it.interruption == "CANCELLED" } == true &&
                            store.load().history.any {
                                val timing = it.timing
                                it.startedAt == run.startedAt && it.finished && it.outcomes.isEmpty() &&
                                    timing != null && timing.open == null &&
                                    timing.intervals.any { interval -> interval.kind == SmartIntervalKind.ACTIVE }
                            }
                    }
                }
                assertFalse(requireNotNull(runBlocking { dao.homeworkForContext(id) }).completed)
            }
        } finally {
            RemoteAiConfigStore.deleteNamed(context, provider)
            runBlocking {
                dao.homeworkForContext(id)?.let { dao.deleteHomework(it) }
                dao.deleteSubject(subject)
                store.save(before, before.plan)
                chats.restore(beforeChats)
            }
        }
    }

    @Test fun editsThreeRealSubjectsAndRestoresTheStartedPlan() {
        val proof = InstrumentationRegistry.getInstrumentation()
        val context = proof.targetContext
        val store = SmartTodayStore(context)
        val dao = LessonDatabase.get(context).dao()
        val before = runBlocking { store.load() }
        val base = System.currentTimeMillis()
        val subjects = listOf("Mathematics", "English", "History").mapIndexed { i, name -> SubjectEntity(base + i, name) }
        val tasks = subjects.map { HomeworkEntity(it.id, it.id, "Review ${it.name}", LocalDate.now().toEpochDay()) }
        runBlocking {
            store.save(SmartTodayState(options = SmartOptions(30)), null)
            subjects.forEach { dao.upsertSubject(it) }
            tasks.forEach { dao.upsertHomework(it) }
        }
        lateinit var model: SmartTodayViewModel
        fun capture(name: String) {
            if (InstrumentationRegistry.getArguments().getString("captureSmartToday") != "1") return
            compose.waitForIdle()
            proof.uiAutomation.takeScreenshot()?.let { image ->
                java.io.File(context.cacheDir, "smart-today-$name.png").outputStream().use {
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                image.recycle()
            }
        }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalWords provides Words("en")) {
                    LessonTheme(Preferences()) {
                        val vm: SmartTodayViewModel = viewModel()
                        SideEffect { model = vm }
                        SmartTodayScreen(vm, onBack = {}, onManageProvider = {})
                    }
                }
            }
            compose.waitUntil(10_000) { model.state.value.ready && model.state.value.subjects.size >= 3 }
            val time = listOf(7, 8, 9)
            subjects.zip(time).forEach { (subject, minutes) ->
                val tag = "smart-today-subject-minutes-subject:${subject.id}"
                compose.onNodeWithTag("smart-today-screen").performScrollToNode(hasTestTag(tag))
                compose.onNodeWithTag(tag).performClick()
                compose.onNodeWithTag("smart-today-edit-minutes").performTextReplacement(minutes.toString())
                compose.onNodeWithTag("smart-today-save-minutes").performClick()
            }
            capture("plan")
            compose.onNodeWithTag("smart-today-start").performClick()
            compose.waitUntil(10_000) { model.state.value.run?.timingStatus == SmartTimingStatus.ACTIVE }
            compose.waitUntil(10_000) { runBlocking { store.load().run != null } }
            runBlocking {
                val saved = store.load().run ?: error("Missing saved plan")
                assertEquals(subjects.map { it.id }.toSet(), saved.plan.steps.mapNotNull { it.subjectId }.toSet())
                assertEquals(24, saved.plan.steps.sumOf { it.plannedMinutes })
            }
            capture("tutor")
            compose.onNodeWithTag("smart-today-session-expanded").assertDoesNotExist()
            compose.onNodeWithTag("lesson-chat-messages").assertIsDisplayed()
            compose.onNodeWithTag("lesson-chat-input").assertIsDisplayed()
            compose.onNodeWithContentDescription("Add an attachment").performClick()
            compose.onNodeWithText("Take a photo").assertIsDisplayed()
            compose.onNodeWithText("Choose a photo").assertIsDisplayed()
            compose.onNodeWithText("Attach a file").assertIsDisplayed()
            proof.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            compose.onNodeWithTag("smart-today-session-details").performClick()
            compose.onNodeWithTag("smart-today-tutor-pause").performClick()
            compose.waitUntil(10_000) { model.state.value.run?.timingStatus == SmartTimingStatus.PAUSED }
            capture("break")
            compose.onNodeWithTag("smart-today-resume").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.run?.timingStatus == SmartTimingStatus.ACTIVE }
            openSessionTasks()
            compose.onNodeWithTag("smart-today-homework-done").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.run?.awaitingNext == true }
            capture("subject-finished")
            compose.onNodeWithTag("smart-today-resume").performScrollTo().performClick()
            compose.waitUntil(10_000) { model.state.value.run?.timingStatus == SmartTimingStatus.ACTIVE }
            compose.runOnIdle { model.finish() }
            compose.waitUntil(10_000) { model.state.value.run?.finished == true }
            capture("report")
            compose.onNodeWithTag("smart-today-screen").performScrollToNode(hasTestTag("smart-today-history"))
            compose.onNodeWithTag("smart-today-history").performClick()
            capture("history")
            compose.waitUntil(10_000) {
                runBlocking { store.load().history.any { it.finished && it.plan.steps.sumOf { step -> step.plannedMinutes } == 24 } }
            }
        } finally {
            runBlocking {
                tasks.forEach { dao.homeworkForContext(it.id)?.let { saved -> dao.deleteHomework(saved) } }
                subjects.forEach { dao.deleteSubject(it) }
                store.save(before, before.plan)
            }
        }
    }
    private fun openSessionTasks() {
        if (compose.onAllNodesWithTag("smart-today-session-expanded").fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithTag("smart-today-session-details").performClick()
        }
        compose.onNodeWithTag("smart-today-session-tasks").performClick()
    }

}

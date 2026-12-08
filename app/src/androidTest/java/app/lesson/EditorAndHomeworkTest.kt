package app.lesson

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.data.*
import app.lesson.ui.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Runs real Compose editors and real Room writes in an isolated test database. */
@RunWith(AndroidJUnit4::class)
class EditorAndHomeworkTest {
    private val compose = createComposeRule()
    private lateinit var db: LessonDatabase
    private val date = LocalDate.of(2026, 11, 28).toEpochDay()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            db = Room.inMemoryDatabaseBuilder(
                InstrumentationRegistry.getInstrumentation().targetContext,
                LessonDatabase::class.java
            ).build()
        }

        override fun after() {
            db.close()
        }
    }).around(compose)

    @Test fun todayTimetableFollowsTheClockAcrossMidnight() {
        val before = LocalDateTime.of(2026, 11, 29, 23, 59)
        val clock = mutableStateOf(before)
        val subjects = listOf(SubjectEntity(1, "Sunday class"), SubjectEntity(2, "Monday class"))
        val lessons = listOf(
            LessonEntity(1, 1, 7, 23 * 60, 60, room = "Sunday classroom"),
            LessonEntity(2, 2, 1, 0, 45, room = "Monday classroom")
        )
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects, lessons, emptyList(), before.toLocalDate().toEpochDay(),
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {},
                        onToggle = {}, clock = clock
                    )
                }
            }
        }
        compose.onNodeWithText("SUNDAY CLASS").assertIsDisplayed()
        compose.runOnIdle { clock.value = before.plusMinutes(1) }
        compose.onNodeWithText("MONDAY CLASS").assertIsDisplayed()
        compose.onNodeWithText("SUNDAY CLASS").assertDoesNotExist()
    }

    @Test fun todayExamWidgetOffersPreparationForUpcomingTests() {
        val monday = LocalDate.of(2026, 11, 30)
        val clock = mutableStateOf(monday.atTime(14, 0))
        val subjects = listOf(SubjectEntity(1, "Mathematics"), SubjectEntity(2, "Chemistry"))
        val lessons = listOf(LessonEntity(1, 1, 1, 9 * 60, 45))
        val homework = listOf(
            HomeworkEntity(6, 1, "Finish workbook", monday.plusDays(1).toEpochDay()),
            HomeworkEntity(7, 2, "Chemical reactions", monday.plusDays(2).toEpochDay(), kind = "EXAM"),
            HomeworkEntity(8, 1, "Past quiz", monday.minusDays(1).toEpochDay(), kind = "EXAM"),
            HomeworkEntity(9, 2, "Completed practical", monday.plusDays(1).toEpochDay(), completed = true, kind = "EXAM"),
        )
        var opened = ""
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects, lessons, homework, monday.toEpochDay(), onDate = {}, todayMode = true,
                        onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                        homeWidgetOrder = listOf("exams"),
                        onOpenHomeWidget = { opened = it }
                    )
                }
            }
        }
        compose.onNodeWithText("Tests and preparation").assertIsDisplayed()
        compose.onNodeWithText("Chemistry: Chemical reactions").assertIsDisplayed()
        compose.onNodeWithText("Past quiz", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Completed practical", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Prepare").performClick()
        assertEquals("exams", opened)
    }

    @Test fun homeWidgetSizePickerPersistsTheSelectedSize() {
        var selected: Pair<String, Int>? = null
        val sizes = mutableStateOf(emptyMap<String, Int>())
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    HomeWidgetsScreen(
                        value = HomeWidgetIds.defaults,
                        onChange = {},
                        sizes = sizes.value,
                        onSizeChange = { id, size ->
                            selected = id to size
                            sizes.value = sizes.value + (id to size)
                        }
                    )
                }
            }
        }
        val size = compose.onNodeWithTag("home-widget-size-lesson")
        size.performScrollTo().assertTextEquals("M").performClick()
        assertEquals("lesson" to HomeWidgetSize.EXPANDED, selected)
        size.assertTextEquals("L").performClick()
        assertEquals("lesson" to HomeWidgetSize.COMPACT, selected)
        size.assertTextEquals("S")
    }

    @Test fun noteEditorOffersPhotoAndShortTextControls() {
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(
                        request = EditRequest("note"), subjects = emptyList(), date = date,
                        onDismiss = {}, onSave = {}, onAddSubject = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Take photo").assertIsDisplayed()
        compose.onNodeWithText("Choose photo").assertIsDisplayed()
        compose.onNodeWithText("Short note (optional)").assertIsDisplayed()
    }

    @Test fun plannerCanCancelAndRestoreClassesWithoutChangingHomework() {
        val monday = LocalDate.of(2026, 11, 30).toEpochDay()
        val subject = SubjectEntity(1, "Mathematics")
        val lesson = LessonEntity(1, 1, 1, 480, room = "Room 17")
        val task = HomeworkEntity(1, 1, "Read chapter three", monday)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 30, 7, 0))
        runBlocking {
            db.dao().upsertSubject(subject)
            db.dao().upsertLesson(lesson)
            db.dao().upsertHomework(task)
        }
        compose.setContent {
            val dates by db.dao().observeClosedLessonDays().collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        listOf(subject), listOf(lesson), listOf(task), monday,
                        onDate = {}, todayMode = false, onAdd = {}, onEdit = {}, onDelete = {},
                        onToggle = {}, clock = clock, closedLessonDays = dates.toSet(),
                        onSetLessonDayClosed = { day, closed ->
                            scope.launch {
                                if (closed) db.dao().closeLessonDay(LessonDayClosureEntity(day))
                                else db.dao().reopenLessonDay(day)
                            }
                        }
                    )
                }
            }
        }
        compose.onNodeWithText("Room 17").assertIsDisplayed()
        compose.onNodeWithText("Day options").performClick()
        compose.onNodeWithText("Mark as no classes").performClick()
        compose.waitUntil(5_000) { runBlocking { db.dao().isLessonDayClosed(monday) } }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Room 17").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Room 17").assertDoesNotExist()
        compose.onNodeWithContentDescription("Read chapter three").assertIsDisplayed()
        compose.onNodeWithText("Day options").performClick()
        compose.onNodeWithText("Restore classes").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Room 17").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Room 17").assertIsDisplayed()
        assertEquals(task, runBlocking { db.dao().allHomework().single() })
    }

    @Test fun editorPersistsAlternatingWeekAndTeacher() {
        val subject = SubjectEntity(1, "Mathematics")
        runBlocking { db.dao().upsertSubject(subject) }
        val saved = AtomicBoolean(false)
        val request = EditRequest("lesson")
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(request, listOf(subject), date, {}, { value ->
                        db.dao().upsertLesson(value as LessonEntity)
                        saved.set(true)
                    }, {})
                }
            }
        }
        compose.onNodeWithText("Week B").performScrollTo().performClick()
        val teacher = compose.onNodeWithText("Teacher (optional)").performScrollTo()
        teacher.performTextInput("Éva Павлова")
        teacher.performImeAction()
        compose.onNodeWithText("Save").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.waitUntil(10_000) { saved.get() }
        val lesson = runBlocking { db.dao().allLessons().single() }
        assertEquals(LessonRecurrence.WEEK_B, lesson.recurrence)
        assertEquals("Éva Павлова", lesson.teacher)
    }

    @Test fun lessonTimeFieldsInsertColonAndKeepEndAligned() {
        val subject = SubjectEntity(1, "Mathematics")
        runBlocking { db.dao().upsertSubject(subject) }
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(EditRequest("lesson"), listOf(subject), date, {}, {}, {})
                }
            }
        }
        val start = compose.onNodeWithText("Start time · HH:MM").performScrollTo()
        start.performClick()
        start.performTextClearance()
        start.performTextInput("09")
        compose.onNodeWithText("09:").assertExists()
        start.performTextInput("30")
        compose.onNodeWithText("09:30").assertExists()
        compose.onNodeWithText("10:15").assertExists()
        val end = compose.onNodeWithText("End time · HH:MM").performScrollTo()
        end.performClick()
        end.performTextClearance()
        end.performTextInput("10")
        compose.onNodeWithText("10:").assertExists()
        end.performTextInput("20")
        compose.onNodeWithText("10:20").assertExists()
    }

    @Test fun activeLessonShowsMinimalClockProgressAndSubject() {
        val subject = SubjectEntity(1, "Mathematics")
        val lesson = LessonEntity(60, 1, 6, 9 * 60, 45, room = "Room 4")
        val earlier = (1L..5L).map { LessonEntity(it, 1, 6, 6 * 60 + it.toInt() * 30, 25) }
        val next = LessonEntity(61, 1, 6, 10 * 60, 45)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 9, 15))
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = earlier + listOf(lesson, next), homework = emptyList(), selectedDate = date,
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                        clock = clock
                    )
                }
            }
        }
        compose.onNodeWithText("MATHEMATICS").assertIsDisplayed()
        compose.onNodeWithText("УРОК 6").assertDoesNotExist()
        compose.onNodeWithText("LESSON 6").assertIsDisplayed()
        val countdown = compose.onNodeWithContentDescription("Time remaining", substring = true).assertIsDisplayed()
        val description = countdown.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
        assertTrue(description.any { it.matches(Regex("Time remaining (30 minutes 0|29 minutes [4-5][0-9]) seconds")) })
        compose.onNodeWithText("NEXT LESSON").assertIsDisplayed()
    }

    @Test fun awayDayPausesLessonAndOffersRecoveredAction() {
        val subject = SubjectEntity(1, "Mathematics")
        val lesson = LessonEntity(5, 1, 6, 9 * 60, 45)
        var recovered = false
        val clock = mutableStateOf(LocalDate.ofEpochDay(date).atTime(9, 15))
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = listOf(lesson), homework = emptyList(), selectedDate = date,
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                        awayDays = setOf(date), onToggleAway = { recovered = true }
                    )
                }
            }
        }
        compose.onNodeWithText("You're home sick today").assertIsDisplayed()
        compose.onNodeWithText("I'm recovered").performClick()
        assertTrue(recovered)
        compose.onNodeWithText("MATHEMATICS").assertDoesNotExist()
    }

    @Test fun upcomingExamOffersVisibleAiPreparationEntry() {
        val subject = SubjectEntity(1, "Mathematics")
        val exam = HomeworkEntity(10, 1, "Fractions and ratios", date, kind = "EXAM")
        val regular = HomeworkEntity(11, 1, "Read chapter", date)
        val prepared = AtomicReference<HomeworkEntity?>(null)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 10, 0))
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = emptyList(), homework = listOf(exam, regular),
                        selectedDate = date, onDate = {}, todayMode = true, onAdd = {}, onEdit = {},
                        onDelete = {}, onToggle = {}, clock = clock,
                        onPrepareExam = { prepared.set(it) }
                    )
                }
            }
        }
        compose.onNodeWithTag("prepare-exam-10").assertIsDisplayed().performClick()
        assertEquals(exam.id, prepared.get()?.id)
        compose.onNodeWithTag("prepare-exam-11").assertDoesNotExist()
    }

    @Test fun examHelperCanContinueFromPlannerDuringBreakAfterExamLesson() {
        val subject = SubjectEntity(1, "Mathematics")
        val completedLesson = LessonEntity(1, 1, 6, 9 * 60, 45)
        val nextLesson = LessonEntity(2, 1, 6, 10 * 60 + 30, 45)
        val exam = HomeworkEntity(12, 1, "Fractions and ratios", date, kind = "EXAM")
        val resumed = AtomicReference<HomeworkEntity?>(null)
        val resumedLesson = AtomicReference<LessonEntity?>(null)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 10, 0))
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = listOf(completedLesson, nextLesson),
                        homework = listOf(exam), selectedDate = date, onDate = {}, todayMode = false,
                        onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                        onContinueExamBreak = { task, lesson -> resumed.set(task); resumedLesson.set(lesson) }
                    )
                }
            }
        }

        compose.onNodeWithText("Exam break").assertIsDisplayed()
        compose.onNodeWithText("Continue exam helper").performClick()
        assertEquals(exam.id, resumed.get()?.id)
        assertEquals(completedLesson.id, resumedLesson.get()?.id)
    }

    @Test fun homeSectionsCanBeHiddenWithoutAffectingPlannerView() {
        val subject = SubjectEntity(1, "Physics")
        val lesson = LessonEntity(1, 1, 6, 9 * 60, 45)
        val assignment = HomeworkEntity(1, 1, "Review notes", date)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 14, 0))
        var todayMode by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = listOf(lesson), homework = listOf(assignment),
                        selectedDate = date, onDate = {}, todayMode = todayMode, onAdd = {}, onEdit = {},
                        onDelete = {}, onToggle = {}, clock = clock,
                        showHomeTimetable = false, showHomeAssignments = false
                    )
                }
            }
        }
        compose.onNodeWithText("Your timetable").assertDoesNotExist()
        compose.onNodeWithText("Assignments").assertDoesNotExist()
        compose.onNodeWithText("Review notes").assertDoesNotExist()
        compose.runOnIdle { todayMode = false }
        compose.onNodeWithText("Your timetable").assertIsDisplayed()
        compose.onNodeWithText("Assignments").assertIsDisplayed()
        compose.onNodeWithText("Review notes").assertIsDisplayed()
    }

    @Test fun homeSectionSettingsEmitPreferenceUpdates() {
        var prefs by mutableStateOf(Preferences())
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(prefs) {
                    SettingsScreen(prefs, onChange = { prefs = it }, onExport = {}, onImport = {}, canRecover = false, onRecover = {})
                }
            }
        }
        compose.onNodeWithText("Home screen").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Show today’s timetable").performScrollTo().performClick()
        assertFalse(prefs.homeTimetable)
        compose.onNodeWithContentDescription("Show assignments").performScrollTo().performClick()
        assertFalse(prefs.homeAssignments)
    }

    @Test fun tripleUpSwipeOpensQuickAccessOnlyAfterThreeSeparateSwipesOnCompactScreen() {
        val subject = SubjectEntity(1, "Mathematics")
        val lesson = LessonEntity(5, 1, 6, 9 * 60, 45)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 9, 15))
        var opened by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    androidx.compose.foundation.layout.Box(Modifier.width(320.dp).height(740.dp)) {
                        if (opened) androidx.compose.material3.Text("Quick access open")
                        else PlannerScreen(
                            subjects = listOf(subject), lessons = listOf(lesson), homework = emptyList(), selectedDate = date,
                            onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                            clock = clock, quickLessonGestureEnabled = true, onStudyLesson = {}, onQuickAccess = { opened = true }
                        )
                    }
                }
            }
        }
        val focus = compose.onNodeWithTag("active-lesson-focus")
        focus.assertIsDisplayed()
        focus.performTouchInput { swipeDown(); swipeDown(); swipeDown() }
        compose.onNodeWithText("Quick access open").assertDoesNotExist()
        focus.performTouchInput { swipeUp() }
        compose.onNodeWithText("Quick access open").assertDoesNotExist()
        focus.performTouchInput { swipeUp() }
        compose.onNodeWithText("Quick access open").assertDoesNotExist()
        focus.performTouchInput { swipeUp() }
        compose.onNodeWithText("Quick access open").assertIsDisplayed()
    }

    @Test fun screenLevelTripleSwipeWorksAcrossTopMiddleAndBottomOverInteractiveChildren() {
        var opened by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    Box(Modifier.fillMaxSize().tripleUpSwipeGesture(true, {}, { opened = true }).testTag("gesture-root")) {
                        Column(Modifier.fillMaxSize()) {
                            repeat(3) { index ->
                                Box(
                                    Modifier.weight(1f).fillMaxWidth().clickable {}.testTag("gesture-zone-$index"),
                                    contentAlignment = androidx.compose.ui.Alignment.Center
                                ) { androidx.compose.material3.Text("Zone $index") }
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("gesture-root").performTouchInput {
            swipe(Offset(width * .07f, height * .31f), Offset(width * .07f, height * .06f), durationMillis = 300)
        }
        assertFalse(opened)
        compose.onNodeWithTag("gesture-root").performTouchInput {
            swipe(Offset(width * .93f, height * .59f), Offset(width * .93f, height * .34f), durationMillis = 300)
        }
        assertFalse(opened)
        compose.onNodeWithTag("gesture-root").performTouchInput {
            swipe(Offset(width * .5f, height * .9f), Offset(width * .5f, height * .62f), durationMillis = 300)
        }
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test fun quickLessonGestureDoesNothingWhenDisabledOrNoLessonIsActive() {
        val subject = SubjectEntity(1, "Mathematics")
        val lesson = LessonEntity(5, 1, 6, 9 * 60, 45)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 9, 15))
        var opened by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = listOf(lesson), homework = emptyList(), selectedDate = date,
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                        clock = clock, quickLessonGestureEnabled = false, onStudyLesson = {}, onQuickAccess = { opened = true }
                    )
                }
            }
        }
        compose.onNodeWithTag("active-lesson-focus").performTouchInput {
            swipeUp(); swipeUp(); swipeUp()
        }
        assertFalse(opened)
        compose.runOnIdle { clock.value = LocalDateTime.of(2026, 11, 28, 8, 0) }
        compose.onNodeWithTag("active-lesson-focus").assertDoesNotExist()
        compose.onRoot().performTouchInput { swipeUp(); swipeUp(); swipeUp() }
        assertFalse(opened)
    }

    @Test fun examQuickAccessAppearsOnlyAfterThreeUpSwipes() {
        val subject = SubjectEntity(1, "Mathematics")
        val lesson = LessonEntity(5, 1, 6, 9 * 60, 45)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 9, 15))
        var opened = false
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(subject), lessons = listOf(lesson), homework = emptyList(), selectedDate = date,
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                        clock = clock, quickLessonGestureEnabled = true, onStudyLesson = {}, onQuickAccess = { opened = true }
                    )
                }
            }
        }
        compose.onNodeWithTag("lesson-quick-access-button").assertDoesNotExist()
        val focus = compose.onNodeWithTag("active-lesson-focus")
        focus.performTouchInput {
            val x = width * .12f
            swipe(Offset(x, height * .38f), Offset(x, height * .08f), durationMillis = 220)
        }
        assertFalse(opened)
        focus.performTouchInput {
            val x = width * .84f
            swipe(Offset(x, height * .68f), Offset(x, height * .40f), durationMillis = 220)
        }
        assertFalse(opened)
        focus.performTouchInput {
            val x = width * .48f
            swipe(Offset(x, height * .96f), Offset(x, height * .66f), durationMillis = 220)
        }
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test fun tripleUpSwipeOpensQuickAccessOnWideScreen() {
        val subject = SubjectEntity(1, "Biology")
        val lesson = LessonEntity(6, 1, 6, 9 * 60, 45)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 9, 15))
        var opened by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    androidx.compose.foundation.layout.Box(Modifier.width(380.dp).height(820.dp)) {
                        if (opened) androidx.compose.material3.Text("Quick access open")
                        else PlannerScreen(
                            subjects = listOf(subject), lessons = listOf(lesson), homework = emptyList(), selectedDate = date,
                            onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                            clock = clock, quickLessonGestureEnabled = true, onStudyLesson = {}, onQuickAccess = { opened = true }
                        )
                    }
                }
            }
        }
        val focus = compose.onNodeWithTag("active-lesson-focus")
        focus.assertIsDisplayed()
        focus.performTouchInput { swipeUp(); swipeUp(); swipeUp() }
        compose.onNodeWithText("Quick access open").assertIsDisplayed()
    }

    @Test fun activeLessonScreenIsMinimalAndShowsCountdownNextLessonAndBreak() {
        val math = SubjectEntity(1, "Mathematics")
        val biology = SubjectEntity(2, "Biology")
        val current = LessonEntity(5, 1, 6, 9 * 60, 45)
        val next = LessonEntity(6, 2, 6, 10 * 60, 45)
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 9, 15))
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(
                        subjects = listOf(math, biology), lessons = listOf(current, next), homework = emptyList(), selectedDate = date,
                        onDate = {}, todayMode = true, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {},
                        clock = clock, onStudyLesson = {}
                    )
                }
            }
        }
        compose.onNodeWithTag("active-lesson-focus").assertIsDisplayed()
        compose.onNodeWithText("I'm sick today").assertDoesNotExist()
        compose.onNodeWithText("MATHEMATICS").assertIsDisplayed()
        compose.onNodeWithText("LESSON 1").assertIsDisplayed()
        compose.onNodeWithText("Biology").assertIsDisplayed()
        compose.onNodeWithText("Break · 09:45–10:00 · 15 min").assertIsDisplayed()
        compose.onNode(hasContentDescription("Time remaining", substring = true)).assertExists()
        compose.onNodeWithText("Today").assertDoesNotExist()
        compose.onNodeWithText("Planner").assertDoesNotExist()
    }

    @Test fun shortenedTimetableSettingsSaveTwoWeekOverrideWithoutEditingLessons() {
        var saved: List<Int>? = null
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    SettingsScreen(
                        p = Preferences(), onChange = {}, onExport = {}, onImport = {}, canRecover = false, onRecover = {},
                        onSetTemporaryBellOverrideRange = { _, days, lesson, pause -> saved = listOf(days, lesson, pause) }
                    )
                }
            }
        }
        compose.onNodeWithText("Timetable").performScrollTo().performClick()
        compose.onNodeWithTag("short-range-14-days").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Apply temporary bells").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(14, 35, 5), saved) }
    }

    @Test fun lessonEditorCanReuseAPreviouslySavedPeriod() {
        val subject = SubjectEntity(1, "Biology")
        val saved = AtomicReference<LessonEntity?>()
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(
                        EditRequest("lesson"), listOf(subject), date, {},
                        { saved.set(it as LessonEntity) }, {},
                        timePresets = listOf(9 * 60 to 50)
                    )
                }
            }
        }
        compose.onNodeWithText("09:00–09:50").performScrollTo().performClick()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(5_000) { saved.get() != null }
        assertEquals(9 * 60, saved.get()!!.startMinute)
        assertEquals(50, saved.get()!!.durationMinutes)
    }

    @Test fun subjectEditorValidatesAndPersistsUnicodeNameAfterStateRestore() {
        val saved = AtomicBoolean(false)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(EditRequest("subject"), emptyList(), date, {}, { value ->
                        db.dao().upsertSubject(value as SubjectEntity)
                        saved.set(true)
                    }, {})
                }
            }
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Subject name").performTextInput("Învățământ — Алгебра")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Învățământ — Алгебра").assertExists()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(10000) { saved.get() }
        runBlocking { assertEquals("Învățământ — Алгебра", db.dao().allSubjects().single().name) }
    }

    @Test fun assignmentEditorSavesRealHomeworkWithSelectedSubjectAndDate() {
        val subject = SubjectEntity(1, "Matematică")
        runBlocking { db.dao().upsertSubject(subject) }
        val saved = AtomicBoolean(false)
        val saveFailure = AtomicReference<Throwable?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    EditSheet(EditRequest("homework"), listOf(subject), date, {}, { value ->
                        try {
                            db.dao().upsertHomework(value as HomeworkEntity)
                            saved.set(true)
                        } catch (failure: Throwable) {
                            saveFailure.set(failure)
                            throw failure
                        }
                    }, {})
                }
            }
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("What needs to be done?").performTextInput("Read pages 8–10")
        compose.onNodeWithText("Test / exam").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Urgent").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(10000) { saved.get() || saveFailure.get() != null }
        assertTrue("Homework save failed: ${saveFailure.get()}", saved.get())
        runBlocking {
            val task = db.dao().allHomework().single()
            assertEquals("Read pages 8–10", task.text)
            assertEquals(1L, task.subjectId)
            assertEquals(date, task.dueEpochDay)
            assertFalse(task.completed)
            assertEquals("EXAM", task.kind)
            assertEquals(3, task.importance)
        }
    }

    @Test fun checkingTheLastHomeworkTodayShowsTheCelebration() {
        val subject = SubjectEntity(1, "Mathematics")
        val clock = mutableStateOf(LocalDateTime.of(2026, 11, 28, 17, 30))
        val assignmentView = mutableStateOf("ALL:DUE:dates")
        runBlocking {
            db.dao().upsertSubject(subject)
            db.dao().upsertHomework(HomeworkEntity(1, 1, "Read chapter one", date))
            db.dao().upsertHomework(HomeworkEntity(2, 1, "Solve the equation", date))
            db.dao().upsertHomework(HomeworkEntity(3, 1, "Read tomorrow", date + 1))
        }
        compose.setContent {
            val tasks by db.dao().observeHomework().collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(listOf(subject), emptyList(), tasks, date, {}, false,
                        {}, {}, {}, { task -> scope.launch { db.dao().setHomeworkCompleted(task.id, !task.completed) } },
                        clock = clock, assignmentView = assignmentView.value,
                        onAssignmentView = { assignmentView.value = it })
                }
            }
        }
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Read chapter one"))
        compose.onNodeWithContentDescription("Read chapter one").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Assignment done").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("All done for today!").assertDoesNotExist()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Solve the equation"))
        compose.onNodeWithContentDescription("Solve the equation").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("All done for today!").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("All done for today!").assertIsDisplayed()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Read tomorrow"))
        compose.onNodeWithContentDescription("Read tomorrow").assertExists()
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("Completed").performScrollTo().performClick()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Read chapter one"))
        compose.onNodeWithContentDescription("Read chapter one").assertIsDisplayed()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Solve the equation"))
        compose.onNodeWithContentDescription("Solve the equation").assertIsDisplayed()
        compose.onNodeWithContentDescription("Read tomorrow").assertDoesNotExist()
    }

    @Test fun completedAssignmentsRemainAccessibleThroughCompletedSmartFilter() {
        val subject = SubjectEntity(1, "Matematică")
        val assignmentView = mutableStateOf("ALL:DUE:dates")
        runBlocking {
            db.dao().upsertSubject(subject)
            db.dao().upsertHomework(HomeworkEntity(1, 1, "Read pages 8–10", date))
        }
        compose.setContent {
            val tasks by db.dao().observeHomework().collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalWords provides Words("en")) {
                LessonTheme(Preferences()) {
                    PlannerScreen(listOf(subject), emptyList(), tasks, date, {}, false,
                        {}, {}, {}, { task -> scope.launch { db.dao().setHomeworkCompleted(task.id, !task.completed) } },
                        assignmentView = assignmentView.value,
                        onAssignmentView = { assignmentView.value = it })
                }
            }
        }
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Read pages 8–10"))
        compose.onNodeWithContentDescription("Read pages 8–10").performClick()
        compose.waitUntil(10000) { runBlocking { db.dao().allHomework().single().completed } }
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Completed"))
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("Completed").performScrollTo().performClick()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Read pages 8–10"))
        compose.onNodeWithContentDescription("Read pages 8–10").assertIsDisplayed()
        compose.onNodeWithContentDescription("Read pages 8–10").performClick()
        compose.waitUntil(10000) { runBlocking { !db.dao().allHomework().single().completed } }
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("No assignments in this view.").assertIsDisplayed()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("All assignments · 1"))
        compose.onNodeWithTag("assignments-controls").performScrollTo()
        compose.onNodeWithText("All assignments · 1").performScrollTo().performClick()
        compose.onNodeWithTag("planner-list").performScrollToNode(hasText("Read pages 8–10"))
        compose.onNodeWithContentDescription("Read pages 8–10").assertIsDisplayed()
        runBlocking { assertEquals(1, db.dao().allHomework().size) }
    }
}

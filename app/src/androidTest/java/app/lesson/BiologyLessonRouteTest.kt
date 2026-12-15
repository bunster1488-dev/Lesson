package app.lesson

import android.Manifest
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.lesson.ai.LessonQuickAccessScreen
import app.lesson.data.LessonContextState
import app.lesson.data.LessonEntity
import app.lesson.data.LessonTimetable
import app.lesson.data.SubjectEntity
import app.lesson.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * Real MainActivity host, PlannerScreen and controls. The shell supplies in-memory lessons
 * and a school clock, not Room, the OS wall clock, or the app's minute-tick receiver.
 */
@RunWith(AndroidJUnit4::class)
class BiologyLessonRouteTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = if (Build.VERSION.SDK_INT >= 33) {
        RuleChain.outerRule(GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)).around(compose)
    } else RuleChain.outerRule(compose)

    private val day = LocalDate.of(2026, 12, 14)
    private val clock = mutableStateOf(day.atTime(8, 53))
    private val words = Words("ru")
    private val subjects = listOf(
        SubjectEntity(1, "Биология", 0xFFBCED8F.toInt()),
        SubjectEntity(2, "Алгебра", 0xFFABC5FF.toInt()),
        SubjectEntity(3, "История", 0xFFFFC78E.toInt()),
        SubjectEntity(4, "Английский", 0xFFD6B4FF.toInt()),
    )
    private val lessons = subjects.mapIndexed { index, subject ->
        LessonEntity(
            id = subject.id, subjectId = subject.id, dayOfWeek = day.dayOfWeek.value,
            startMinute = 9 * 60 + index * 55, durationMinutes = 45,
            room = listOf("Каб. 204", "Каб. 312", "Каб. 108", "Каб. 215")[index],
        )
    }

    @Test fun upcomingToFocusAndBackToTimetable() {
        // MainActivity already owns a ComposeView. Reuse it rather than installing a second root.
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { SchoolDay() }
        }
        val focus = compose.onNodeWithTag("active-lesson-focus")
        val today = compose.onNodeWithTag("today-list")
        val upcoming = compose.onNodeWithText("Биология · 09:00–09:45", substring = true)
        today.assertIsDisplayed()
        focus.assertDoesNotExist()
        compose.onNodeWithText("08:53").assertIsDisplayed()
        compose.onNodeWithText("Следующий урок").assertIsDisplayed()
        upcoming.assertIsDisplayed()
        capture("before")

        val started = SystemClock.elapsedRealtime()
        compose.runOnIdle { clock.value = day.atTime(9, 12, 24) }
        focus.assertIsDisplayed()
        today.assertDoesNotExist()
        compose.onNodeWithText("БИОЛОГИЯ").assertIsDisplayed()
        compose.onNodeWithText("УРОК 1").assertIsDisplayed()
        checkCountdown(started)
        val exit = compose.onNodeWithText("Выйти из режима урока")
        val quickAccess = compose.onNodeWithText("Быстрый доступ к уроку")
        exit.assertDoesNotExist()
        capture("active")
        compose.onNodeWithText("Алгебра").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Перемена · 09:45–09:55 · 10 мин").performScrollTo().assertIsDisplayed()

        fun openAfterThreeSwipes() {
            repeat(2) {
                focus.performTouchInput { swipeUp() }
                focus.assertIsDisplayed()
                quickAccess.assertDoesNotExist()
                exit.assertDoesNotExist()
            }
            focus.performTouchInput { swipeUp() }
            quickAccess.assertIsDisplayed()
            focus.assertDoesNotExist()
            exit.assertIsDisplayed().assertHasClickAction()
        }
        openAfterThreeSwipes()
        // System Back from quick access returns to this lesson, not the timetable.
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        focus.assertIsDisplayed()
        today.assertDoesNotExist()
        quickAccess.assertDoesNotExist()
        exit.assertDoesNotExist()
        openAfterThreeSwipes()
        exit.performTouchInput { click() }
        focus.assertDoesNotExist()
        quickAccess.assertDoesNotExist()
        exit.assertDoesNotExist()
        today.assertIsDisplayed()
        upcoming.assertDoesNotExist()
        compose.onNodeWithText("Вернуться в режим урока").assertIsDisplayed()
        compose.onNodeWithText("09:12").assertIsDisplayed()
        compose.onNodeWithText("Расписание").assertIsDisplayed()
        capture("after")
        today.performScrollToKey("lesson-1")
        compose.onNodeWithText("Биология").assertIsDisplayed()
        compose.onNodeWithText("09:00").assertIsDisplayed()
        compose.onNodeWithText("09:45").assertIsDisplayed()
    }

    private fun checkCountdown(started: Long) {
        val spoken = compose.onNode(hasContentDescription("Осталось времени", substring = true))
            .assertIsDisplayed().fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        val match = requireNotNull(Regex("Осталось времени ([0-9]+) минут ([0-9]+) секунд").matchEntire(spoken)) { spoken }
        val seconds = match.groupValues[2].toInt()
        val remaining = match.groupValues[1].toInt() * 60 + seconds
        // 09:12:24 -> 09:45:00. The real second ticker can advance during a slow first frame.
        val expected = 32 * 60 + 36
        val elapsed = ((SystemClock.elapsedRealtime() - started) / 1000L).toInt()
        assertTrue(spoken, seconds in 0..59 && remaining in (expected - elapsed - 1)..expected)
    }

    private fun capture(stage: String) {
        val image = compose.onNodeWithTag("school-day").captureToImage().asAndroidBitmap()
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        cache.resolve("lesson-biology-$stage.png").outputStream().use {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Composable private fun SchoolDay() {
        val now = clock.value
        val active = LessonTimetable.contextState(lessons, now.hour * 60 + now.minute) as? LessonContextState.Active
        var paused by remember(active?.lesson?.id) { mutableStateOf(false) }
        var quickLesson by remember(active?.lesson?.id) { mutableStateOf<LessonEntity?>(null) }
        val focused = active != null && !paused
        CompositionLocalProvider(LocalWords provides words) {
            LessonTheme(Preferences(theme = "amoled", accent = 3, reducedMotion = true, haptics = false)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // Capture only the safe app viewport, without system icons or the emulator clock.
                    Box(Modifier.fillMaxSize().systemBarsPadding().testTag("school-day")) {
                        val quick = quickLesson
                        if (quick != null) {
                            BackHandler { quickLesson = null }
                            LessonQuickAccessScreen(
                                sessionKey = lessonFocusKey(quick.id, day),
                                context = subjects.single { it.id == quick.subjectId }.name,
                                onLeaveLesson = {
                                    paused = true
                                    quickLesson = null
                                },
                                onStart = {},
                            )
                        } else Column(Modifier.fillMaxSize()) {
                            if (!focused) {
                                val date = day.format(DateTimeFormatter.ofPattern("EEE, d MMM", words.locale))
                                    .replaceFirstChar { it.titlecase(words.locale) }
                                LessonMainHeader(words.today, date) {
                                    LessonIconButton(onClick = {}) { Icon(Icons.Outlined.Widgets, "Настроить главный экран") }
                                    LessonIconButton(onClick = {}) { Icon(Icons.Outlined.Add, words.add, tint = MaterialTheme.colorScheme.primary) }
                                    LessonIconButton(onClick = {}) { Icon(Icons.Outlined.MoreHoriz, "Другие действия") }
                                }
                            }
                            PlannerScreen(
                                subjects = subjects, lessons = lessons, homework = emptyList(),
                                selectedDate = day.toEpochDay(), onDate = {}, todayMode = true,
                                onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                                homeWidgetOrder = listOf("lesson", "clock", "schedule"),
                                homeWidgetSizes = mapOf("clock" to HomeWidgetSize.COMPACT),
                                onQuickAccess = { quickLesson = it },
                                showLessonFocus = !paused, onLeaveLessonFocus = { paused = true },
                                onResumeLessonFocus = { paused = false },
                            )
                        }
                        if (!focused && quick == null) LessonDock(
                            selected = 0, onSelect = {}, onMenu = {}, reducedMotion = true,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
    }
}

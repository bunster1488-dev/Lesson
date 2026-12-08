package app.lesson

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.ui.LessonMainHeader
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.PlannerScreen
import app.lesson.ui.Preferences
import app.lesson.ui.Words
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrangeCalendarAppearanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightOrangeCalendarKeepsTodayAndSelectionDistinct() = verifyCalendar("light")
    @Test fun amoledOrangeCalendarKeepsTodayAndSelectionDistinct() = verifyCalendar("amoled")

    private fun verifyCalendar(theme: String) {
        val words = Words("ru")
        val monday = LocalDate.of(2026, 12, 7)
        val tuesday = monday.plusDays(1)
        val clock = mutableStateOf(monday.atTime(16, 0))
        val selected = mutableStateOf(monday.toEpochDay())
        val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(words.locale)
        var actionContrast = 0f
        compose.setContent {
            CompositionLocalProvider(LocalWords provides words) {
                LessonTheme(Preferences(theme = theme, customAccentColor = 0xFFFFC78E.toInt(), reducedMotion = true)) {
                    val scheme = MaterialTheme.colorScheme
                    val accent = scheme.primary.luminance() + .05f
                    val neutral = (if (theme == "light") scheme.surfaceDim else scheme.surfaceBright).luminance() + .05f
                    SideEffect { actionContrast = maxOf(neutral, accent) / minOf(neutral, accent) }
                    Column(Modifier.fillMaxSize().background(scheme.background).testTag("orange-calendar")) {
                        LessonMainHeader(words.today, "Пн, 7 дек.") {}
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                            PlannerScreen(
                                emptyList(), emptyList(), emptyList(), selected.value, onDate = { selected.value = it },
                                todayMode = false, onAdd = {}, onEdit = {}, onDelete = {}, onToggle = {}, clock = clock,
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Пн, 7 дек.").assertIsDisplayed()
        compose.runOnIdle { assertTrue("Action text contrast was $actionContrast", actionContrast >= 4.5f) }
        val current = compose.onNodeWithContentDescription(monday.format(fullDate)).assertIsSelected()
        val other = compose.onNodeWithContentDescription(tuesday.format(fullDate)).assertIsNotSelected()
        other.performClick().assertIsSelected()
        current.assertIsNotSelected()
        val image = compose.onNodeWithTag("orange-calendar").captureToImage()
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("orange-calendar-$theme.png")
            .outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        current.performClick().assertIsSelected()
    }
}

package app.lesson

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.lesson.ui.LessonSystemBars
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonLaunchBarsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun lightThemeKeepsBrightIconsUntilTheDarkLaunchCoverFades() {
        val theme = mutableStateOf<String?>(null)
        val elapsed = mutableFloatStateOf(0f)
        compose.setContent { LessonSystemBars(theme.value, elapsed) }
        assertDarkIcons(false)
        compose.runOnIdle {
            theme.value = "light"
            elapsed.floatValue = 200f
        }
        assertDarkIcons(false)
        compose.runOnIdle { elapsed.floatValue = 410f }
        assertDarkIcons(false)
        compose.runOnIdle { elapsed.floatValue = 490f }
        assertDarkIcons(true)
        compose.runOnIdle { theme.value = "amoled" }
        assertDarkIcons(false)
    }

    @Test fun skippingOrCancellingTheLaunchImmediatelyRestoresTheLiveSystemTheme() {
        val visible = mutableStateOf(true)
        val night = mutableStateOf(false)
        val elapsed = mutableFloatStateOf(0f)
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply {
                val mode = if (night.value) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            }
            CompositionLocalProvider(LocalConfiguration provides config) {
                LessonSystemBars("system", if (visible.value) elapsed else null)
            }
        }
        assertDarkIcons(false)
        // Reduced motion, activity pause, a tap or a new intent can dismiss before the first frame.
        compose.runOnIdle { visible.value = false }
        assertDarkIcons(true)
        compose.runOnIdle { elapsed.floatValue = 120f }
        assertDarkIcons(true)
        compose.runOnIdle { night.value = true }
        assertDarkIcons(false)
        compose.runOnIdle { night.value = false }
        assertDarkIcons(true)
    }

    @Test fun firstRunModalWaitsForTheLogoAndForegroundAndDoesNotReplay() {
        val covered = mutableStateOf(true)
        val launches = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent { AfterLessonLaunch(covered.value) { launches.incrementAndGet() } }
        compose.waitForIdle()
        assertEquals(0, launches.get())

        // Mimic a user leaving while the logo is playing. onPause drops the cover.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.runOnIdle { covered.value = false }
        assertEquals(0, launches.get())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(5_000) { launches.get() == 1 }

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(1, launches.get())
    }

    private fun assertDarkIcons(expected: Boolean) = compose.runOnIdle {
        val window = compose.activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals("status bar", expected, bars.isAppearanceLightStatusBars)
        assertEquals("navigation bar", expected, bars.isAppearanceLightNavigationBars)
    }
}

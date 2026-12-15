package app.lesson

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.lesson.lessupdate.LessUpdateStore
import java.util.UUID
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationRouteRestorationTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val reminders = hasText("Reminders") or hasText("Напоминания") or hasText("Mementouri")
    private val menu = hasContentDescription("Lesson menu") or hasContentDescription("Меню Lesson") or
        hasContentDescription("Meniu Lesson")
    private val cards = hasText("LessCards")

    @Test fun onlyOpenNotificationsSurviveRecreationAndFreshTapsStillWork() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val setup = context.getSharedPreferences("lesson-first-run", Context.MODE_PRIVATE)
        val keys = listOf("product-tour-seen", "notification-prompted", "background-check-shown")
        val previous = keys.associateWith { if (setup.contains(it)) setup.getBoolean(it, false) else null }
        // Nonexistent targets exercise navigation without adding or editing a reminder or card.
        val reminder = Intent(context, MainActivity::class.java).setAction(LessUpdateStore.OPEN_REMINDER)
            .setData(Uri.fromParts("lesson-reminder", UUID.randomUUID().toString(), null))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val card = Intent(context, MainActivity::class.java).setAction(LessUpdateStore.OPEN_CARD)
            .setData(Uri.parse("lesson-card:${Long.MAX_VALUE}/${Long.MAX_VALUE - 1}"))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            setup.edit().apply { keys.forEach { putBoolean(it, true) } }.commit()
            val initial = Intent(reminder).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<MainActivity>(initial).use { scenario ->
                fun send(intent: Intent) = scenario.onActivity {
                    instrumentation.callActivityOnNewIntent(it, Intent(intent))
                }
                fun returnHome() {
                    scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                    await(menu)
                    scenario.recreate()
                    await(menu)
                    compose.onNode(reminders).assertDoesNotExist()
                    compose.onNode(cards).assertDoesNotExist()
                }

                await(reminders)
                scenario.recreate()
                await(reminders)
                returnHome()

                // The very same target is a new delivery, not the previously dismissed one.
                send(reminder)
                await(reminders)
                send(card)
                await(cards)
                // Simulate Android retaining the original launch intent after a newer delivery.
                // ActivityScenario also matches lifecycle callbacks by the initial intent.
                scenario.onActivity { it.setIntent(initial) }
                scenario.recreate()
                await(cards)
                returnHome()
            }
        } finally {
            setup.edit().apply {
                previous.forEach { (key, value) ->
                    if (value == null) remove(key) else putBoolean(key, value)
                }
            }.commit()
        }
    }

    private fun await(matcher: SemanticsMatcher) {
        compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(matcher).assertIsDisplayed()
    }
}

package app.lesson

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.system.LessonLiveUpdate
import app.lesson.lessupdate.CardReviewTarget
import app.lesson.lessupdate.LessUpdateLink
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.ui.LessonApp
import app.lesson.ui.LessonViewModel
import app.lesson.system.WearChatRelay
import app.lesson.update.StartupMaintenance
import app.lesson.update.UpdateAutomation
import kotlinx.coroutines.CompletableDeferred

class MainActivity: ComponentActivity() {
    private companion object {
        val launches = LessonLaunchGate()
        const val LINK_SEQUENCE = "lesson.link.sequence"
        const val LINK_REMINDER = "lesson.link.reminder"
        const val LINK_CARD = "lesson.link.card"
    }

    private var showingLaunch by mutableStateOf(false)
    private var smartTodayRequest by mutableIntStateOf(0)
    private var updatesRequest by mutableIntStateOf(0)
    private var lessUpdateLink by mutableStateOf<LessUpdateLink?>(null)
    private var lessUpdateSequence = 0

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lesson)
        super.onCreate(savedInstanceState)
        showingLaunch = launches.take(
            launcher = intent?.action == Intent.ACTION_MAIN && intent?.data == null,
            restoring = savedInstanceState != null,
            animatorsEnabled = ValueAnimator.areAnimatorsEnabled(),
        )
        val platformSplashRemoved = if (showingLaunch && Build.VERSION.SDK_INT >= 31) {
            CompletableDeferred<Unit>().also { handoff ->
                splashScreen.setOnExitAnimationListener { splash ->
                    splash.remove()
                    handoff.complete(Unit)
                }
            }
        } else null
        if (savedInstanceState == null) {
            openSmartTodayIfRequested(intent)
            openUpdatesIfRequested(intent)
            openLessUpdateIfRequested(intent)
        } else {
            // The original intent may be stale or replaced by a plain launcher intent.
            lessUpdateSequence = savedInstanceState.getInt(LINK_SEQUENCE)
            val reminder = savedInstanceState.getString(LINK_REMINDER)
            val card = savedInstanceState.getLongArray(LINK_CARD)?.takeIf { it.size == 2 }
                ?.let { CardReviewTarget(it[0], it[1]) }
            if (reminder != null || card != null) {
                lessUpdateLink = LessUpdateLink(lessUpdateSequence, reminder, card)
            }
        }
        enableEdgeToEdge()
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        setContent {
            val model = viewModel<LessonViewModel>()
            val launchTime = remember { mutableFloatStateOf(0f) }
            Box {
                LessonApp(
                    vm = model, smartTodayRequest = smartTodayRequest, lessUpdateLink = lessUpdateLink,
                    updatesRequest = updatesRequest, launchTime = if (showingLaunch) launchTime else null,
                )
                if (showingLaunch) LessonLaunch(model, launchTime, platformSplashRemoved) { showingLaunch = false }
            }
        }
        StartupMaintenance.scheduleAfterDisplay(window.decorView, applicationContext)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val link = lessUpdateLink ?: return
        outState.putInt(LINK_SEQUENCE, link.sequence)
        link.reminderId?.let { outState.putString(LINK_REMINDER, it) }
        link.card?.let { outState.putLongArray(LINK_CARD, longArrayOf(it.deckId, it.cardId)) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showingLaunch = false
        setIntent(intent)
        openSmartTodayIfRequested(intent)
        openLessUpdateIfRequested(intent)
        openUpdatesIfRequested(intent)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (showingLaunch) showingLaunch = false
    }

    override fun onPause() {
        showingLaunch = false
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        WearChatRelay.setVisible(this, this, true)
    }

    override fun onStop() {
        WearChatRelay.setVisible(this, this, false)
        super.onStop()
    }

    private fun openLessUpdateIfRequested(intent: Intent?) {
        val data = intent?.data ?: return
        when (intent.action) {
            LessUpdateStore.OPEN_REMINDER -> if (data.scheme == "lesson-reminder") {
                val id = data.schemeSpecificPart
                if (runCatching { java.util.UUID.fromString(id).toString() == id }.getOrDefault(false)) {
                    lessUpdateLink = LessUpdateLink(++lessUpdateSequence, reminderId = id)
                }
            }
            LessUpdateStore.OPEN_CARD -> if (data.scheme == "lesson-card") {
                val pair = data.schemeSpecificPart.split('/').map { it.toLongOrNull() ?: -1L }
                if (pair.size == 2 && pair.all { it > 0 }) {
                    lessUpdateLink = LessUpdateLink(++lessUpdateSequence, card = CardReviewTarget(pair[0], pair[1]))
                }
            }
        }
    }

    private fun openUpdatesIfRequested(intent: Intent?) {
        if (intent?.action == UpdateAutomation.notificationAction &&
            UpdateAutomation.validNotificationVersion(intent.getStringExtra(UpdateAutomation.versionExtra))
        ) updatesRequest++
    }

    private fun openSmartTodayIfRequested(intent: Intent?) {
        if (LessonLiveUpdate.opensSmartToday(intent)) {
            smartTodayRequest++
        }
    }
}

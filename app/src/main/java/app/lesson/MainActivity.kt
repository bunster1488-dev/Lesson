package app.lesson

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.lesson.system.LessonLiveUpdate
import app.lesson.lessupdate.CardReviewTarget
import app.lesson.lessupdate.LessUpdateLink
import app.lesson.lessupdate.LessUpdateStore
import app.lesson.ui.LessonApp
import app.lesson.ui.WearCompanionApp
import app.lesson.system.WearBridgeProvider
import app.lesson.system.WearChatRelay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity: ComponentActivity() {
    private var smartTodayRequest by mutableIntStateOf(0)
    private var lessUpdateLink by mutableStateOf<LessUpdateLink?>(null)
    private var lessUpdateSequence = 0

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openSmartTodayIfRequested(intent)
        openLessUpdateIfRequested(intent)
        if (packageName != WearBridgeProvider.COMPANION) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    LessUpdateStore.get(applicationContext).refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Log.w("LessUpdate", "Could not restore scheduled reminders")
                }
            }
        }
        enableEdgeToEdge()
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        setContent {
            if (packageName == WearBridgeProvider.COMPANION) WearCompanionApp()
            else LessonApp(smartTodayRequest = smartTodayRequest, lessUpdateLink = lessUpdateLink)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openSmartTodayIfRequested(intent)
        openLessUpdateIfRequested(intent)
    }

    override fun onStart() {
        super.onStart()
        WearChatRelay.setVisible(this, this, true)
    }

    override fun onResume() {
        super.onResume()
        if (packageName == WearBridgeProvider.MAIN && WearBridgeProvider.usesLegacy(this)) {
            WearBridgeProvider.startChatRelay(this)
        }
    }

    override fun onStop() {
        WearChatRelay.setVisible(this, this, false)
        super.onStop()
    }

    private fun openLessUpdateIfRequested(intent: Intent?) {
        if (packageName == WearBridgeProvider.COMPANION) return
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

    private fun openSmartTodayIfRequested(intent: Intent?) {
        if (packageName != WearBridgeProvider.COMPANION && LessonLiveUpdate.opensSmartToday(intent)) {
            smartTodayRequest++
        }
    }
}

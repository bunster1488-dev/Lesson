package app.lesson

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed

/** A startup modal can take focus only after the decoration is gone and the app is foregrounded. */
@Composable
internal fun AfterLessonLaunch(launchVisible: Boolean, action: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentAction by rememberUpdatedState(action)
    LaunchedEffect(lifecycle, launchVisible) {
        if (!launchVisible) lifecycle.withResumed { currentAction() }
    }
}

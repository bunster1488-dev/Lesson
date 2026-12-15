package app.lesson.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/** Use Android's device-tuned feedback after the action, and never bypass either haptics switch. */
internal fun View.lessonOutcomeHaptic(enabled: Boolean, succeeded: Boolean) {
    if (!enabled) return
    lessonOutcomeHapticType(Build.VERSION.SDK_INT, succeeded)?.let { performHapticFeedback(it) }
}

internal fun lessonOutcomeHapticType(api: Int, succeeded: Boolean): Int? = when {
    api >= 30 -> if (succeeded) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
    succeeded -> HapticFeedbackConstants.KEYBOARD_TAP
    else -> null
}

package app.lesson.ui

import android.view.HapticFeedbackConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LessonTactileTest {
    @Test fun newAndroidDistinguishesAcceptedFromRejectedAction() {
        assertEquals(HapticFeedbackConstants.CONFIRM, lessonOutcomeHapticType(36, true))
        assertEquals(HapticFeedbackConstants.REJECT, lessonOutcomeHapticType(30, false))
    }

    @Test fun olderAndroidKeepsAGentleConfirmationWithoutFakingAnErrorPattern() {
        assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, lessonOutcomeHapticType(26, true))
        assertNull(lessonOutcomeHapticType(29, false))
    }
}

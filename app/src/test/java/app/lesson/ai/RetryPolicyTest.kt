package app.lesson.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {
    @Test fun backoffGrowsAndCapsAtOneMinute() {
        assertEquals(1_000L, RetryPolicy.delayMillis(1, null))
        assertEquals(2_000L, RetryPolicy.delayMillis(2, null))
        assertEquals(60_000L, RetryPolicy.delayMillis(10, null))
    }

    @Test fun honorsRetryAfterAndSeparatesTransientFromPermanentHttpErrors() {
        assertEquals(7_000L, RetryPolicy.delayMillis(1, "7"))
        assertEquals(60_000L, RetryPolicy.delayMillis(2, "120"))
        assertTrue(RemoteAiHttpException(429, "rate limited").retryable)
        assertTrue(RemoteAiHttpException(503, "unavailable").retryable)
        assertFalse(RemoteAiHttpException(401, "invalid key").retryable)
        assertFalse(RemoteAiHttpException(404, "model not found").retryable)
    }
}

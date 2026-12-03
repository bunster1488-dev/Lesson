package app.lesson.diary

import app.lesson.ai.RemoteAiHttpException
import app.lesson.ui.Words
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryVisionRetryTest {
    private val now = 1_700_000_000_000L

    @Test
    fun classifiesRateLimitUpstreamAndQuotas() {
        assertEquals(VisionLimit.REQUEST_RATE, failure(source = "openrouter_free_tier_per_minute").visionLimit())
        assertEquals(VisionLimit.PROVIDER_BUSY, failure(source = "upstream_provider_shared_pool").visionLimit())
        assertEquals(VisionLimit.DAILY_QUOTA, failure(source = "openrouter_free_tier_per_day").visionLimit())
        assertEquals(VisionLimit.CREDITS, failure(status = 402).visionLimit())
        assertEquals(VisionLimit.CREDITS, failure(code = "insufficient_quota").visionLimit())
        assertEquals(VisionLimit.IN_FLIGHT, failure(status = 402, source = "in_flight_budget_exhausted").visionLimit())
        assertNull(failure(status = 401).visionLimit())
    }

    @Test
    fun retryHonorsBothServerHeaders() {
        val withReset = failure(retryAfter = "3", resetAt = (now + 8_000L).toString())
        assertEquals(8_000L, withReset.visionServerWaitMillis(now))
        assertEquals(8_000L, withReset.visionAutoRetryMillis(now))
        val httpDate = failure(retryAfter = "Tue, 14 Nov 2023 22:13:29 GMT")
        assertEquals(9_000L, httpDate.visionAutoRetryMillis(Instant.parse("2023-11-14T22:13:20Z").toEpochMilli()))
        assertEquals(120_000L, failure(retryAfter = "120").visionServerWaitMillis(now))
        assertNull(failure(retryAfter = "120").visionAutoRetryMillis(now))
        assertNull(failure(source = "openrouter_free_tier_per_day").visionAutoRetryMillis(now))
        assertNull(failure(status = 402).visionAutoRetryMillis(now))
    }

    @Test
    fun recoversWithExactlyOneRetryAndResetsWaitingUi() {
        runBlocking {
            var attempts = 0
            val waits = mutableListOf<Long?>()
            val response = retryDiaryVision(
                onWait = { waits += it },
                nowMillis = { now },
                wait = { assertEquals(4_000L, it) },
            ) {
                if (++attempts == 1) throw failure(retryAfter = "4")
                "test image recognized"
            }
            assertEquals("test image recognized", response)
            assertEquals(2, attempts)
            assertEquals(listOf(4_000L, null), waits)
        }
    }

    @Test
    fun persistentRateLimitIsReturnedAfterTheSecondRequest() {
        runBlocking {
            var attempts = 0
            val secondFailure = failure(retryAfter = "50")
            val returned = runCatching {
                retryDiaryVision(onWait = {}, nowMillis = { now }, wait = {}) {
                    if (++attempts == 1) throw failure()
                    throw secondFailure
                }
            }.exceptionOrNull()
            assertSame(secondFailure, returned)
            assertEquals(2, attempts)
        }
    }

    @Test
    fun cancellationStopsWaitingAndNeverResendsTheImage() {
        runBlocking {
            var attempts = 0
            val waits = mutableListOf<Long?>()
            val returned = runCatching {
                retryDiaryVision(onWait = { waits += it }, nowMillis = { now }, wait = { throw CancellationException() }) {
                    attempts++
                    throw failure()
                }
            }.exceptionOrNull()
            assertTrue(returned is CancellationException)
            assertEquals(1, attempts)
            assertEquals(listOf(2_000L, null), waits)
        }
    }

    @Test
    fun russianRateLimitDoesNotReportKeyFailure() {
        val upstream = describeVisionError(Words("ru"), failure(source = "upstream_provider_shared_pool"))
        assertTrue(upstream.contains("429"))
        assertTrue(upstream.contains("перегружен"))
        assertFalse(upstream.contains("ключ"))
        val account = describeVisionError(Words("ru"), failure(source = "openrouter_free_tier_per_day"))
        assertTrue(account.contains("Дневная квота"))
    }

    private fun failure(
        status: Int = 429,
        source: String = "",
        retryAfter: String? = null,
        resetAt: String? = null,
        code: String = "",
    ) = RemoteAiHttpException(
        status, "Test response", retryAfter = retryAfter, rateLimitReset = resetAt,
        limitSource = source, errorCode = code,
    )
}

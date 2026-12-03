package app.lesson.diary

import app.lesson.ai.RemoteAiHttpException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private const val MAX_AUTO_WAIT_MS = 30_000L
private const val UPSTREAM_WAIT_MS = 2_000L

internal enum class VisionLimit {
    PROVIDER_BUSY, REQUEST_RATE, DAILY_QUOTA, CREDITS, IN_FLIGHT
}

internal fun RemoteAiHttpException.visionLimit(): VisionLimit? {
    val source = limitSource.lowercase(Locale.ROOT)
    if (status == 402) return if (source == "openrouter_in_flight_budget" || source == "in_flight_budget_exhausted") {
        VisionLimit.IN_FLIGHT
    } else VisionLimit.CREDITS
    if (status != 429) return null

    val providerHint = providerMessage.lowercase(Locale.ROOT)
    return when {
        source == "upstream_provider_shared_pool" -> VisionLimit.PROVIDER_BUSY
        source == "openrouter_free_tier_per_minute" -> VisionLimit.REQUEST_RATE
        "per_day" in source || "daily" in source || "daily" in providerHint ||
            "per-day" in providerHint || "per day" in providerHint -> VisionLimit.DAILY_QUOTA
        errorCode.equals("insufficient_quota", ignoreCase = true) ||
            "insufficient_quota" in source || "billing_hard_limit" in source -> VisionLimit.CREDITS
        "rate-limited upstream" in providerHint -> VisionLimit.PROVIDER_BUSY
        else -> VisionLimit.REQUEST_RATE
    }
}

internal fun RemoteAiHttpException.visionServerWaitMillis(nowMillis: Long): Long? {
    val raw = retryAfter?.trim()?.takeIf(String::isNotEmpty)
    val seconds = raw?.toLongOrNull()?.takeIf { it >= 0L }
    val retryAt = if (seconds == null && raw != null) {
        runCatching { ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            .getOrNull()
    } else null
    val delayFromRetryAfter = when {
        seconds != null -> seconds.coerceAtMost(Long.MAX_VALUE / 1000L) * 1000L
        retryAt != null -> (retryAt - nowMillis).coerceAtLeast(0L)
        else -> null
    }
    // OpenRouter returns Unix milliseconds, while other services may use Unix seconds.
    val delayFromReset = rateLimitReset?.trim()?.toLongOrNull()?.takeIf { it > 0L }?.let {
        val resetAt = if (it < 10_000_000_000L) it * 1000L else it
        (resetAt - nowMillis).coerceAtLeast(0L)
    }
    return listOfNotNull(delayFromRetryAfter, delayFromReset).maxOrNull()
}

internal fun RemoteAiHttpException.visionAutoRetryMillis(nowMillis: Long): Long? {
    val limit = visionLimit() ?: return null
    if (limit == VisionLimit.DAILY_QUOTA || limit == VisionLimit.CREDITS) return null
    val serverWait = visionServerWaitMillis(nowMillis)
    if (limit == VisionLimit.IN_FLIGHT && serverWait == null) return null
    val wait = (serverWait ?: UPSTREAM_WAIT_MS).coerceAtLeast(1_000L)
    return wait.takeIf { it <= MAX_AUTO_WAIT_MS }
}

/** One automatic retry to the original endpoint/model, with no fallback or early retry. */
internal suspend fun <T> retryDiaryVision(
    onWait: (Long?) -> Unit,
    nowMillis: () -> Long = System::currentTimeMillis,
    wait: suspend (Long) -> Unit = { delay(it) },
    request: suspend () -> T,
): T {
    try {
        return request()
    } catch (http: RemoteAiHttpException) {
        val retryMillis = http.visionAutoRetryMillis(nowMillis()) ?: throw http
        onWait(retryMillis)
        try {
            wait(retryMillis)
        } finally {
            onWait(null)
        }
        return request()
    }
}

@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.network.sse

import dev.abeta.kmp.core.error.AppError
import dev.abeta.kmp.core.error.SerializationError
import dev.abeta.kmp.network.client.containsHeaderIgnoreCase
import dev.abeta.kmp.network.client.mapTransportThrowable
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.charsets.TooLongLineException

internal const val SSE_ACCEPT_HEADER = "text/event-stream"
internal const val SSE_CACHE_CONTROL = "no-cache"
internal const val SSE_ACCEPT_ENCODING = "identity"
internal const val HEADER_LAST_EVENT_ID = "Last-Event-ID"
internal const val MIN_RECONNECT_DELAY_MS: Long = 250L

private const val BACKOFF_MULTIPLIER = 2L
private const val MAX_BACKOFF_SHIFT = 30
private const val MAX_CAUSE_CHAIN_DEPTH = 8

internal fun HttpRequestBuilder.applySseHeaders(
    headers: Map<String, String>,
    lastEventId: String?,
) {
    headers.forEach { (name, value) ->
        if (!name.equals(HEADER_LAST_EVENT_ID, ignoreCase = true)) {
            this.headers.remove(name)
            header(name, value)
        }
    }
    if (!headers.containsHeaderIgnoreCase(HttpHeaders.Accept)) {
        header(HttpHeaders.Accept, SSE_ACCEPT_HEADER)
    }
    if (!headers.containsHeaderIgnoreCase(HttpHeaders.CacheControl)) {
        header(HttpHeaders.CacheControl, SSE_CACHE_CONTROL)
    }
    if (!headers.containsHeaderIgnoreCase(HttpHeaders.AcceptEncoding)) {
        this.headers.remove(HttpHeaders.AcceptEncoding)
        header(HttpHeaders.AcceptEncoding, SSE_ACCEPT_ENCODING)
    }
    if (!lastEventId.isNullOrBlank()) {
        this.headers.remove(HEADER_LAST_EVENT_ID)
        header(HEADER_LAST_EVENT_ID, lastEventId)
    }
}

internal fun computeReconnectDelayMillis(
    policy: SseReconnectPolicy,
    attemptIndex: Int,
    serverRetryMillis: Long?,
    rateLimitRetryAfterMillis: Long?,
): Long {
    val flooredServerRetry = serverRetryMillis?.coerceAtLeast(MIN_RECONNECT_DELAY_MS)
    val hinted = rateLimitRetryAfterMillis ?: flooredServerRetry
    return if (hinted != null) {
        hinted.coerceIn(0L, policy.maxDelayMillis)
    } else {
        exponentialBackoffMillis(policy, attemptIndex)
    }
}

internal fun mapSseThrowable(
    path: String,
    throwable: Throwable,
): AppError {
    var cursor: Throwable? = throwable
    var depth = 0
    while (cursor != null && depth < MAX_CAUSE_CHAIN_DEPTH) {
        if (cursor is TooLongLineException || cursor is SsePayloadLimitExceededException) {
            return SerializationError(
                message = cursor.message ?: "SSE frame exceeded maximum allowed size for $path",
                cause = throwable,
            )
        }
        cursor = cursor.cause
        depth += 1
    }
    return mapTransportThrowable(path, throwable)
}

private fun exponentialBackoffMillis(
    policy: SseReconnectPolicy,
    attemptIndex: Int,
): Long {
    var delayMs = policy.initialDelayMillis
    if (delayMs > 0L) {
        repeat(attemptIndex.coerceAtMost(MAX_BACKOFF_SHIFT)) {
            delayMs =
                if (delayMs > policy.maxDelayMillis / BACKOFF_MULTIPLIER) {
                    policy.maxDelayMillis
                } else {
                    delayMs * BACKOFF_MULTIPLIER
                }
        }
    }
    return delayMs.coerceAtMost(policy.maxDelayMillis)
}

package dev.abeta.kmp.network.sse

import dev.abeta.kmp.core.error.AppError
import dev.abeta.kmp.core.error.NetworkError
import dev.abeta.kmp.core.error.RateLimitError
import dev.abeta.kmp.core.error.isRetryable
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.time.Clock
import dev.abeta.kmp.core.time.SystemClock
import dev.abeta.kmp.network.client.HttpMethodType
import dev.abeta.kmp.network.client.elapsedSince
import dev.abeta.kmp.network.client.extractRetryAfterMillis
import dev.abeta.kmp.network.client.mapStatusError
import dev.abeta.kmp.network.ports.NetworkMetric
import dev.abeta.kmp.network.ports.NetworkTelemetrySink
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.LineEnding
import io.ktor.utils.io.readLineStrict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow

private const val MAX_SSE_LINE_BYTES: Long = 65_536L
private const val RAPID_CLOSE_WINDOW_MS: Long = 1_000L
private const val MAX_RAPID_RESET_BURST: Int = 3

/**
 * Ktor-backed streaming [SseTransport] using `prepareGet` and incremental `ByteReadChannel.readLine()`.
 *
 * Tracks `Last-Event-ID` and server-provided `retry:` hints across bounded reconnection attempts,
 * maps non-2xx responses and transport failures to typed [AppError] instances, and never swallows
 * [CancellationException].
 */
class KtorSseTransport(
    private val httpClient: HttpClient,
    private val clock: Clock = SystemClock(),
    private val telemetrySink: NetworkTelemetrySink? = null,
) : SseTransport {
    override fun connect(
        path: String,
        headers: Map<String, String>,
        queryParams: Map<String, String>,
        lastEventId: String?,
        reconnectPolicy: SseReconnectPolicy,
    ): Flow<AppResult<SseEvent>> =
        channelFlow {
            val requestSpec = SseRequestSpec(path = path, headers = headers, queryParams = queryParams)
            val initialEventId =
                lastEventId?.takeIf { it.isNotBlank() }
                    ?: headers.entries
                        .firstOrNull { it.key.equals(HEADER_LAST_EVENT_ID, ignoreCase = true) }
                        ?.value
                        ?.takeIf { it.isNotBlank() }
            val state = SseStreamState(lastSeenEventId = initialEventId, serverRetryMillis = null)
            var active = true

            while (active) {
                when (val outcome = executeAttempt(requestSpec, state)) {
                    AttemptOutcome.Completed -> {
                        active = false
                    }

                    is AttemptOutcome.StreamClosed -> {
                        val backoffAttempt = state.recordStreamClosed(outcome)
                        active =
                            scheduleReconnectIfAllowed(
                                policy = reconnectPolicy,
                                attemptIndex = state.reconnectAttempts,
                                delayAttemptIndex = backoffAttempt,
                                serverRetryMillis = state.serverRetryMillis,
                                rateLimitRetryAfterMillis = null,
                            )
                        if (active) {
                            state.reconnectAttempts += 1
                        }
                    }

                    is AttemptOutcome.Failed -> {
                        val canRetry =
                            outcome.error.isRetryable &&
                                scheduleReconnectIfAllowed(
                                    policy = reconnectPolicy,
                                    attemptIndex = state.reconnectAttempts,
                                    delayAttemptIndex = state.reconnectAttempts,
                                    serverRetryMillis = state.serverRetryMillis,
                                    rateLimitRetryAfterMillis = outcome.retryAfterMillis,
                                )
                        if (canRetry) {
                            state.reconnectAttempts += 1
                        } else {
                            send(AppResult.Failure(outcome.error))
                            active = false
                        }
                    }
                }
            }
        }.buffer(Channel.RENDEZVOUS)

    @Suppress("TooGenericExceptionCaught")
    private suspend fun ProducerScope<AppResult<SseEvent>>.executeAttempt(
        spec: SseRequestSpec,
        state: SseStreamState,
    ): AttemptOutcome {
        val startedAt = clock.nowEpochMillis()
        return try {
            val statement =
                httpClient.prepareGet(spec.path) {
                    timeout {
                        requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                        socketTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    }
                    applySseHeaders(spec.headers, state.lastSeenEventId)
                    spec.queryParams.forEach { (name, value) -> parameter(name, value) }
                }
            statement.execute { response ->
                handlePreparedResponse(response, state, startedAt)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            val error = mapSseThrowable(spec.path, throwable)
            emitMetric(
                url = spec.path,
                statusCode = null,
                durationMillis = elapsedSince(clock, startedAt),
                isSuccess = false,
                errorType = throwable::class.simpleName ?: error.code,
            )
            AttemptOutcome.Failed(error = error, retryAfterMillis = null)
        }
    }

    private suspend fun ProducerScope<AppResult<SseEvent>>.handlePreparedResponse(
        response: HttpResponse,
        state: SseStreamState,
        startedAt: Long,
    ): AttemptOutcome {
        val requestUrl =
            response.call.request.url
                .toString()
        val status = response.status
        return when {
            status == HttpStatusCode.NoContent -> {
                emitMetric(requestUrl, status.value, elapsedSince(clock, startedAt), isSuccess = true)
                AttemptOutcome.Completed
            }

            !status.isSuccess() -> {
                val retryAfterMillis = extractRetryAfterMillis(response.headers, clock.nowEpochMillis())
                val error = mapStatusError(status, requestUrl, retryAfterMillis)
                failPreparedResponse(
                    url = requestUrl,
                    statusCode = status.value,
                    startedAt = startedAt,
                    error = error,
                    retryAfterMillis = (error as? RateLimitError)?.retryAfterMillis,
                )
            }

            !hasEventStreamContentType(response) -> {
                val actualContentType = response.headers[HttpHeaders.ContentType].orEmpty()
                val error =
                    NetworkError(
                        statusCode = status.value,
                        message =
                            "Expected Content-Type '$SSE_ACCEPT_HEADER' for $requestUrl, got '$actualContentType'.",
                    )
                failPreparedResponse(
                    url = requestUrl,
                    statusCode = status.value,
                    startedAt = startedAt,
                    error = error,
                    retryAfterMillis = null,
                )
            }

            else -> {
                val emittedCount = streamEvents(response, state)
                val durationMillis = elapsedSince(clock, startedAt)
                emitMetric(requestUrl, status.value, durationMillis, isSuccess = true)
                AttemptOutcome.StreamClosed(
                    receivedEvents = emittedCount > 0,
                    durationMillis = durationMillis,
                )
            }
        }
    }

    private fun failPreparedResponse(
        url: String,
        statusCode: Int,
        startedAt: Long,
        error: AppError,
        retryAfterMillis: Long?,
    ): AttemptOutcome.Failed {
        emitMetric(
            url = url,
            statusCode = statusCode,
            durationMillis = elapsedSince(clock, startedAt),
            isSuccess = false,
            errorType = error::class.simpleName ?: error.code,
        )
        return AttemptOutcome.Failed(error = error, retryAfterMillis = retryAfterMillis)
    }

    private fun hasEventStreamContentType(response: HttpResponse): Boolean {
        val contentType = response.headers[HttpHeaders.ContentType]?.trim().orEmpty()
        return contentType.startsWith(SSE_ACCEPT_HEADER, ignoreCase = true)
    }

    private suspend fun ProducerScope<AppResult<SseEvent>>.streamEvents(
        response: HttpResponse,
        state: SseStreamState,
    ): Int {
        val channel = response.bodyAsChannel()
        val parser = SseLineParser(initialLastEventId = state.lastSeenEventId)
        var emittedCount = 0
        while (true) {
            val line =
                channel.readLineStrict(limit = MAX_SSE_LINE_BYTES, lineEnding = LineEnding.Lenient) ?: break
            val event = parser.parseLine(line)
            state.syncFrom(parser)
            if (event != null) {
                emittedCount += 1
                send(AppResult.Success(event))
            }
        }
        return emittedCount
    }

    private suspend fun scheduleReconnectIfAllowed(
        policy: SseReconnectPolicy,
        attemptIndex: Int,
        delayAttemptIndex: Int,
        serverRetryMillis: Long?,
        rateLimitRetryAfterMillis: Long?,
    ): Boolean {
        val allowed = policy.enabled && attemptIndex < policy.maxReconnectAttempts
        if (allowed) {
            val delayMillis =
                computeReconnectDelayMillis(
                    policy = policy,
                    attemptIndex = delayAttemptIndex,
                    serverRetryMillis = serverRetryMillis,
                    rateLimitRetryAfterMillis = rateLimitRetryAfterMillis,
                )
            if (delayMillis > 0L) {
                delay(delayMillis)
            }
        }
        return allowed
    }

    private fun emitMetric(
        url: String,
        statusCode: Int?,
        durationMillis: Long,
        isSuccess: Boolean,
        errorType: String? = null,
    ) {
        telemetrySink?.onRequestComplete(
            NetworkMetric(
                method = HttpMethodType.GET.name,
                url = url,
                statusCode = statusCode,
                durationMillis = durationMillis,
                isSuccess = isSuccess,
                errorType = errorType,
            ),
        )
    }

    private data class SseRequestSpec(
        val path: String,
        val headers: Map<String, String>,
        val queryParams: Map<String, String>,
    )

    private class SseStreamState(
        var lastSeenEventId: String?,
        var serverRetryMillis: Long?,
        var reconnectAttempts: Int = 0,
        var consecutiveRapidCloses: Int = 0,
    ) {
        fun syncFrom(parser: SseLineParser) {
            lastSeenEventId = parser.lastEventId
            if (parser.lastRetryMillis != null) {
                serverRetryMillis = parser.lastRetryMillis
            }
        }

        fun recordStreamClosed(outcome: AttemptOutcome.StreamClosed): Int {
            val isLongLived = outcome.durationMillis >= RAPID_CLOSE_WINDOW_MS
            when {
                outcome.receivedEvents && isLongLived -> {
                    reconnectAttempts = 0
                    consecutiveRapidCloses = 0
                }

                outcome.receivedEvents && consecutiveRapidCloses < MAX_RAPID_RESET_BURST -> {
                    consecutiveRapidCloses += 1
                    reconnectAttempts = 0
                }

                else -> {
                    consecutiveRapidCloses += 1
                }
            }
            return maxOf(reconnectAttempts, (consecutiveRapidCloses - 1).coerceAtLeast(0))
        }
    }

    private sealed interface AttemptOutcome {
        data object Completed : AttemptOutcome

        data class StreamClosed(
            val receivedEvents: Boolean,
            val durationMillis: Long,
        ) : AttemptOutcome

        data class Failed(
            val error: AppError,
            val retryAfterMillis: Long?,
        ) : AttemptOutcome
    }
}

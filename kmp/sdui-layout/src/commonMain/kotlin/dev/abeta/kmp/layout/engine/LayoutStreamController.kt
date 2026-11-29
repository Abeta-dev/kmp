package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.contracts.SnippetDeltaPatch
import dev.abeta.kmp.contracts.SseStreamSpec
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.network.sse.SseEvent
import dev.abeta.kmp.network.sse.SseReconnectPolicy
import dev.abeta.kmp.network.sse.SseTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

internal class LayoutStreamController(
    private val scope: CoroutineScope,
    private val sseTransport: SseTransport?,
    private val logger: AppLogger,
    private val onPatch: (SnippetDeltaPatch) -> Unit,
    private val onStreamingChanged: (Boolean) -> Unit,
) {
    private data class StreamState(
        val generation: Long = 0L,
        val activeJob: Job? = null,
    )

    private val streamState = MutableStateFlow(StreamState())

    fun observe(
        path: String,
        headers: Map<String, String> = emptyMap(),
        lastEventId: String? = null,
        reconnectPolicy: SseReconnectPolicy = SseReconnectPolicy(),
    ): Job? {
        val transport = sseTransport
        val cleanPath = path.trim()
        if (transport == null || cleanPath.isEmpty()) {
            stop()
            return null
        }
        var previousJob: Job? = null
        val activeGen =
            streamState
                .updateAndGet { prev ->
                    previousJob = prev.activeJob
                    StreamState(generation = prev.generation + 1L, activeJob = null)
                }.generation
        previousJob?.cancel()
        onStreamingChanged(true)
        val job =
            scope.launch {
                try {
                    transport
                        .connect(
                            path = cleanPath,
                            headers = headers,
                            lastEventId = lastEventId,
                            reconnectPolicy = reconnectPolicy,
                        ).transformWhile<AppResult<SseEvent>, Unit> { result ->
                            if (streamState.value.generation != activeGen) {
                                false
                            } else {
                                processEventResult(result, cleanPath, activeGen)
                            }
                        }.collect()
                } finally {
                    var shouldNotifyStopped = false
                    streamState.update { current ->
                        if (current.generation == activeGen) {
                            shouldNotifyStopped = true
                            current.copy(activeJob = null)
                        } else {
                            shouldNotifyStopped = false
                            current
                        }
                    }
                    if (shouldNotifyStopped) {
                        onStreamingChanged(false)
                    }
                }
            }
        attachOrCancelJob(job, activeGen)
        return job
    }

    private fun attachOrCancelJob(
        job: Job,
        activeGen: Long,
    ) {
        var shouldCancel = false
        streamState.update { current ->
            when {
                current.generation != activeGen -> {
                    shouldCancel = true
                    current
                }

                job.isActive -> {
                    shouldCancel = false
                    current.copy(activeJob = job)
                }

                else -> {
                    shouldCancel = false
                    current
                }
            }
        }
        if (shouldCancel) {
            job.cancel()
        }
    }

    fun observeFromSpec(spec: SseStreamSpec): Job? {
        if (!spec.autoConnect || sseTransport == null) return null
        return observe(
            path = spec.path,
            headers = spec.headers,
            reconnectPolicy = buildReconnectPolicy(spec),
        )
    }

    fun stop() {
        val previous =
            streamState.getAndUpdate { prev ->
                StreamState(generation = prev.generation + 1L, activeJob = null)
            }
        previous.activeJob?.cancel()
        onStreamingChanged(false)
    }

    private fun processEventResult(
        result: AppResult<SseEvent>,
        path: String,
        activeGen: Long,
    ): Boolean =
        when (result) {
            is AppResult.Failure -> {
                logger.warn(TAG, "SSE stream error on '$path': ${result.error.message}")
                streamState.value.generation == activeGen
            }

            is AppResult.Success -> {
                if (streamState.value.generation != activeGen) {
                    false
                } else {
                    val patch = decodePatchOrNull(result.value, path)
                    if (patch != null) {
                        onPatch(patch)
                        !patch.done && streamState.value.generation == activeGen
                    } else {
                        true
                    }
                }
            }
        }

    private fun decodePatchOrNull(
        event: SseEvent,
        path: String,
    ): SnippetDeltaPatch? {
        val raw = event.data.trim()
        if (raw.isEmpty()) return null
        return try {
            SduiJson.decodeFromString(SnippetDeltaPatch.serializer(), raw)
        } catch (exception: SerializationException) {
            logger.warn(TAG, "Ignoring malformed SSE delta frame on '$path': ${exception.message}")
            null
        } catch (exception: IllegalArgumentException) {
            logger.warn(TAG, "Ignoring invalid SSE delta frame on '$path': ${exception.message}")
            null
        }
    }

    private fun buildReconnectPolicy(spec: SseStreamSpec): SseReconnectPolicy {
        val retryDelay = spec.retryMs?.coerceAtLeast(0L)
        return if (retryDelay != null) {
            SseReconnectPolicy(
                initialDelayMillis = retryDelay,
                maxDelayMillis = maxOf(retryDelay, SseReconnectPolicy.DEFAULT_MAX_DELAY_MILLIS),
            )
        } else {
            SseReconnectPolicy()
        }
    }

    private companion object {
        const val TAG = "LayoutController"
    }
}

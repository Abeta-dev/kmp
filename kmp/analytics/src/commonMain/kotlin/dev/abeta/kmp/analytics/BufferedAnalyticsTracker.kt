package dev.abeta.kmp.analytics

import dev.abeta.kmp.core.coroutines.DefaultDispatcherProvider
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.storage.KeyValueStore
import dev.abeta.kmp.core.time.Clock
import dev.abeta.kmp.core.time.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Async sink receiving batched [AnalyticsEvent] payloads for network or file delivery.
 */
fun interface AnalyticsBatchSink {
    /** Delivers a non-empty [events] batch and returns [AppResult.Success] when durable server receipt is confirmed. */
    suspend fun sendBatch(events: List<AnalyticsEvent>): AppResult<Unit>
}

/**
 * Offline-buffered, batch-dispatching [AnalyticsTracker] backed by [KeyValueStore] durability.
 *
 * Events and impressions enqueue synchronously without blocking callers on disk I/O; persistence
 * is coalesced onto [ioDispatcher] when [scope] is active and synchronized during [flush].
 */
class BufferedAnalyticsTracker(
    private val sink: AnalyticsBatchSink,
    private val backingStore: KeyValueStore,
    private val clock: Clock = SystemClock(),
    private val scope: CoroutineScope? = null,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val flushIntervalMillis: Long = DEFAULT_FLUSH_INTERVAL_MILLIS,
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE,
    private val storageKey: String = DEFAULT_STORAGE_KEY,
    private val json: Json = DefaultAnalyticsJson,
    private val ioDispatcher: CoroutineDispatcher = DefaultDispatcherProvider().io,
) : AnalyticsTracker {
    private data class QueuedEntry(
        val sequenceId: Long,
        val event: AnalyticsEvent,
    )

    private data class QueueState(
        val nextSequenceId: Long,
        val entries: List<QueuedEntry>,
    )

    private val stateLock = createAnalyticsLock()
    private val flushMutex = Mutex()
    private val persistMutex = Mutex()
    private val queueState: MutableStateFlow<QueueState>
    private val _queuedEvents: MutableStateFlow<List<AnalyticsEvent>>
    private val autoFlushScheduled = MutableStateFlow(false)
    private var stateVersion: Long = 0L
    private var persistedVersion: Long = 0L
    private var periodicJob: Job? = null
    private var persistJob: Job? = null

    init {
        val loaded = loadPersistedAnalytics(backingStore, storageKey, json)
        val initialEntries =
            loaded.mapIndexed { index, event ->
                QueuedEntry(sequenceId = index.toLong() + 1L, event = event)
            }
        queueState =
            MutableStateFlow(
                QueueState(
                    nextSequenceId = initialEntries.size.toLong(),
                    entries = initialEntries,
                ),
            )
        _queuedEvents = MutableStateFlow(loaded)
    }

    /** Observable snapshot of buffered events waiting to be delivered. */
    val queuedEvents: StateFlow<List<AnalyticsEvent>> = _queuedEvents.asStateFlow()

    /** Starts background periodic flushing when a [CoroutineScope] was provided. */
    @Suppress("TooGenericExceptionCaught")
    fun startPeriodicFlush() {
        val activeScope = scope ?: return
        if (flushIntervalMillis <= 0L) return
        stateLock.withLock {
            if (periodicJob?.isActive != true) {
                val launched =
                    activeScope.launch {
                        while (isActive) {
                            delay(flushIntervalMillis)
                            try {
                                flush()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                // Keep periodic flushing alive across unexpected sink exceptions.
                            }
                        }
                    }
                periodicJob = launched
                launched.invokeOnCompletion {
                    stateLock.withLock {
                        if (periodicJob === launched) {
                            periodicJob = null
                        }
                    }
                }
            }
        }
    }

    /** Cancels periodic background flushing without discarding queued events. */
    fun stopPeriodicFlush() {
        val jobToCancel =
            stateLock.withLock {
                val existing = periodicJob
                periodicJob = null
                existing
            }
        jobToCancel?.cancel()
    }

    override fun track(event: AnalyticsEvent) {
        val timestamped =
            if (event.timestampEpochMillis == null) {
                event.copy(timestampEpochMillis = clock.nowEpochMillis())
            } else {
                event
            }
        enqueueInternal(timestamped)
    }

    override fun trackImpression(payload: AnalyticsTrackingPayload) {
        enqueueInternal(
            AnalyticsEvent(
                name = payload.eventName,
                properties = payload.properties,
                timestampEpochMillis = clock.nowEpochMillis(),
                category = AnalyticsCategory.IMPRESSION,
            ),
        )
    }

    /**
     * Flushes buffered events in chunks up to [batchSize], preserving any events enqueued while a
     * batch is in flight, dropping non-retryable 4xx / validation batches to prevent
     * head-of-line blocking, and halting on retryable failures. Returns the count of delivered events.
     */
    suspend fun flush(): AppResult<Int> =
        flushMutex.withLock {
            try {
                var delivered = 0
                val chunkSize = batchSize.coerceAtLeast(1)
                while (true) {
                    val batchEntries = stateLock.withLock { queueState.value.entries.take(chunkSize) }
                    if (batchEntries.isEmpty()) {
                        return@withLock AppResult.Success(delivered)
                    }
                    val outcome = sink.sendBatch(batchEntries.map { it.event })
                    when {
                        outcome is AppResult.Success -> {
                            delivered += batchEntries.size
                            dropProcessedEntries(batchEntries)
                        }

                        outcome is AppResult.Failure && isNonRetryableBatchError(outcome.error) -> {
                            dropProcessedEntries(batchEntries)
                        }

                        outcome is AppResult.Failure -> {
                            return@withLock AppResult.Failure(outcome.error)
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                AppResult.Success(delivered)
            } finally {
                withContext(NonCancellable) {
                    val targetVersion = stateLock.withLock { stateVersion }
                    persistPendingSnapshots(targetVersion = targetVersion)
                }
            }
        }

    /** Discards all queued events from memory and schedules persistent storage cleanup. */
    fun clearQueue() {
        stateLock.withLock {
            queueState.value = queueState.value.copy(entries = emptyList())
            _queuedEvents.value = emptyList()
            stateVersion += 1L
            scheduleCoalescedPersistenceLocked()
        }
    }

    private fun enqueueInternal(event: AnalyticsEvent) {
        val capacity = maxQueueSize.coerceAtLeast(1)
        val updatedSize =
            stateLock.withLock {
                val current = queueState.value
                val nextId = current.nextSequenceId + 1L
                val bounded = (current.entries + QueuedEntry(nextId, event)).takeLast(capacity)
                queueState.value = QueueState(nextSequenceId = nextId, entries = bounded)
                _queuedEvents.value = bounded.map { it.event }
                stateVersion += 1L
                scheduleCoalescedPersistenceLocked()
                bounded.size
            }
        if (updatedSize >= batchSize) {
            scheduleCoalescedAutoFlush()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun scheduleCoalescedAutoFlush() {
        val activeScope = scope ?: return
        if (!activeScope.isActive || !autoFlushScheduled.compareAndSet(expect = false, update = true)) {
            return
        }
        val job =
            activeScope.launch {
                try {
                    flush()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // Retryable events remain persisted for future flush attempts.
                }
            }
        job.invokeOnCompletion {
            autoFlushScheduled.value = false
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun scheduleCoalescedPersistenceLocked() {
        val activeScope = scope ?: return
        if (!activeScope.isActive || persistJob?.isActive == true) return
        var failed = false
        val launched =
            activeScope.launch {
                try {
                    persistPendingSnapshots()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    failed = true
                }
            }
        persistJob = launched
        launched.invokeOnCompletion { cause ->
            stateLock.withLock {
                if (persistJob === launched) {
                    persistJob = null
                }
                val succeeded = cause == null && !failed
                val hasPending = persistedVersion < stateVersion && activeScope.isActive
                if (succeeded && hasPending) {
                    scheduleCoalescedPersistenceLocked()
                }
            }
        }
    }

    private fun dropProcessedEntries(processed: List<QueuedEntry>) {
        val processedIds = processed.map { it.sequenceId }.toHashSet()
        stateLock.withLock {
            val current = queueState.value
            val remaining = current.entries.filterNot { it.sequenceId in processedIds }
            queueState.value = current.copy(entries = remaining)
            _queuedEvents.value = remaining.map { it.event }
            stateVersion += 1L
            scheduleCoalescedPersistenceLocked()
        }
    }

    private suspend fun persistPendingSnapshots(targetVersion: Long? = null) {
        persistMutex.withLock {
            while (true) {
                val pending =
                    stateLock.withLock {
                        val limit = targetVersion ?: stateVersion
                        if (persistedVersion >= limit || persistedVersion >= stateVersion) {
                            null
                        } else {
                            stateVersion to _queuedEvents.value
                        }
                    } ?: return@withLock
                val (versionToPersist, events) = pending
                withContext(ioDispatcher) {
                    writePersistedAnalytics(backingStore, storageKey, json, events)
                }
                stateLock.withLock {
                    if (versionToPersist > persistedVersion) {
                        persistedVersion = versionToPersist
                    }
                }
            }
        }
    }

    companion object {
        const val DEFAULT_BATCH_SIZE: Int = 10
        const val DEFAULT_FLUSH_INTERVAL_MILLIS: Long = 5_000L
        const val DEFAULT_MAX_QUEUE_SIZE: Int = 1_000
        const val DEFAULT_STORAGE_KEY: String = "abeta_analytics_offline_queue"
    }
}

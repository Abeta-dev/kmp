package dev.abeta.kmp.state.sync

import dev.abeta.kmp.core.coroutines.DefaultDispatcherProvider
import dev.abeta.kmp.core.error.OfflineError
import dev.abeta.kmp.core.error.ValidationError
import dev.abeta.kmp.core.identity.RandomUuidGenerator
import dev.abeta.kmp.core.identity.UuidGenerator
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.storage.KeyValueStore
import dev.abeta.kmp.core.time.Clock
import dev.abeta.kmp.core.time.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * Durable offline mutation record waiting to be synchronized with a remote backend.
 */
@Serializable
data class QueuedMutation(
    val id: String,
    val type: String,
    val payload: JsonElement,
    val createdAtEpochMillis: Long,
    val retryCount: Int = 0,
)

/**
 * Aggregate metrics describing the current [OfflineMutationQueue] backlog.
 *
 * @property quarantinedStorageKey Non-null when the persisted queue blob could not be fully decoded at
 * startup: the original bytes were copied to this [KeyValueStore] key (instead of being silently dropped)
 * so hosts can surface an error, report it, or attempt recovery. Mutations that still decoded are kept.
 */
data class OfflineQueueStatus(
    val pendingCount: Int,
    val isFlushing: Boolean = false,
    val lastFlushedEpochMillis: Long? = null,
    val droppedDeadLetters: Int = 0,
    val quarantinedStorageKey: String? = null,
)

/**
 * Summary emitted after executing [OfflineMutationQueue.flush].
 */
data class FlushReport(
    val succeeded: Int,
    val retainedForRetry: Int,
    val droppedDeadLetters: Int,
)

private const val MAX_QUARANTINE_ENTRIES = 3

/**
 * Local-first durable FIFO mutation queue backed by a [KeyValueStore] and bounded capacity.
 *
 * Ensures mutations triggered while offline survive app restarts and retry safely when flushed.
 */
class OfflineMutationQueue(
    private val backingStore: KeyValueStore,
    private val clock: Clock = SystemClock(),
    private val uuidGenerator: UuidGenerator = RandomUuidGenerator(),
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE,
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val storageKey: String = DEFAULT_STORAGE_KEY,
    private val json: Json = DefaultSyncJson,
    private val ioDispatcher: CoroutineDispatcher = DefaultDispatcherProvider().io,
) {
    private val mutex = Mutex()
    private val flushMutex = Mutex()
    private val initialLoad = loadPersisted()
    private var unquarantinedRaw: String? = initialLoad.unquarantinedRaw
    private val _queue = MutableStateFlow(initialLoad.mutations)
    private val _status =
        MutableStateFlow(
            OfflineQueueStatus(
                pendingCount = initialLoad.mutations.size,
                quarantinedStorageKey = initialLoad.quarantinedKey,
            ),
        )

    /** Observable ordered list of pending mutations. */
    val queue: StateFlow<List<QueuedMutation>> = _queue.asStateFlow()

    /** Observable summary counters and flush state. */
    val status: StateFlow<OfflineQueueStatus> = _status.asStateFlow()

    /** Appends a mutation of [type] with [payload], evicting the oldest entry if [maxQueueSize] is reached. */
    suspend fun enqueue(
        type: String,
        payload: JsonElement,
        id: String = uuidGenerator.nextId(),
    ): QueuedMutation =
        mutex.withLock {
            val item =
                QueuedMutation(
                    id = id,
                    type = type,
                    payload = payload,
                    createdAtEpochMillis = clock.nowEpochMillis(),
                )
            val combined = (_queue.value.filterNot { it.id == item.id } + item).takeLast(maxQueueSize.coerceAtLeast(1))
            persistAndEmit(combined)
            item
        }

    /** Removes a single queued mutation by [id]. */
    suspend fun remove(id: String) {
        mutex.withLock {
            persistAndEmit(_queue.value.filterNot { it.id == id })
        }
    }

    /** Clears all pending mutations and any quarantined corrupt queue blobs from memory and durable storage. */
    suspend fun clear() {
        mutex.withLock {
            val quarantinePrefix = "$storageKey$QUARANTINE_KEY_SUFFIX"
            val currentQuarantinedKey = _status.value.quarantinedStorageKey
            withContext(ioDispatcher) {
                backingStore.remove(storageKey)
                val quarantineKeys =
                    buildSet {
                        if (currentQuarantinedKey != null && currentQuarantinedKey != storageKey) {
                            add(currentQuarantinedKey)
                        }
                        runCatching { backingStore.keys() }
                            .getOrDefault(emptySet())
                            .filterTo(this) { it.startsWith(quarantinePrefix) }
                    }
                quarantineKeys.forEach { key -> runCatching { backingStore.remove(key) } }
            }
            unquarantinedRaw = null
            _queue.value = emptyList()
            _status.value = OfflineQueueStatus(pendingCount = 0)
        }
    }

    /**
     * Attempts to flush every pending mutation sequentially through [handler].
     *
     * Releases the queue state mutex around [handler] I/O so concurrent enqueues remain unblocked,
     * immediately dequeues and persists each succeeded item to prevent duplicate replay on mid-flush
     * cancellation, stops without consuming retries on [OfflineError], and drops non-retryable
     * [ValidationError] items immediately.
     */
    suspend fun flush(handler: suspend (QueuedMutation) -> AppResult<Unit>): FlushReport =
        flushMutex.withLock {
            val snapshot =
                mutex.withLock {
                    val current = _queue.value
                    if (current.isNotEmpty()) {
                        _status.value = _status.value.copy(isFlushing = true)
                    }
                    current
                }
            if (snapshot.isEmpty()) {
                return@withLock FlushReport(succeeded = 0, retainedForRetry = 0, droppedDeadLetters = 0)
            }

            var succeeded = 0
            var retainedForRetry = 0
            var deadLetters = 0

            try {
                for (index in snapshot.indices) {
                    val item = snapshot[index]
                    when (val outcome = processMutationResult(item, handler(item))) {
                        MutationFlushStep.Succeeded -> {
                            succeeded++
                        }

                        MutationFlushStep.StoppedOffline -> {
                            retainedForRetry += snapshot.size - index
                            break
                        }

                        MutationFlushStep.DroppedDeadLetter -> {
                            deadLetters++
                        }

                        MutationFlushStep.RetainedForRetry -> {
                            retainedForRetry++
                        }
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    mutex.withLock {
                        _status.value =
                            _status.value.copy(
                                pendingCount = _queue.value.size,
                                isFlushing = false,
                                lastFlushedEpochMillis = clock.nowEpochMillis(),
                            )
                    }
                }
            }

            FlushReport(
                succeeded = succeeded,
                retainedForRetry = retainedForRetry,
                droppedDeadLetters = deadLetters,
            )
        }

    private suspend fun processMutationResult(
        item: QueuedMutation,
        result: AppResult<Unit>,
    ): MutationFlushStep =
        when (result) {
            is AppResult.Success -> {
                removeProcessedItemNonCancellable(item)
                MutationFlushStep.Succeeded
            }

            is AppResult.Failure -> {
                when (result.error) {
                    is OfflineError -> {
                        MutationFlushStep.StoppedOffline
                    }

                    is ValidationError -> {
                        removeProcessedItemNonCancellable(item, droppedIncrement = 1)
                        MutationFlushStep.DroppedDeadLetter
                    }

                    else -> {
                        val updatedRetry = item.retryCount + 1
                        if (updatedRetry >= maxRetries) {
                            removeProcessedItemNonCancellable(item, droppedIncrement = 1)
                            MutationFlushStep.DroppedDeadLetter
                        } else {
                            updateRetryCountNonCancellable(item, updatedRetry)
                            MutationFlushStep.RetainedForRetry
                        }
                    }
                }
            }
        }

    private enum class MutationFlushStep {
        Succeeded,
        StoppedOffline,
        DroppedDeadLetter,
        RetainedForRetry,
    }

    private suspend fun removeProcessedItemNonCancellable(
        item: QueuedMutation,
        droppedIncrement: Int = 0,
    ) {
        withContext(NonCancellable) {
            mutex.withLock {
                val updated =
                    _queue.value.filterNot { existing ->
                        existing.id == item.id && existing.createdAtEpochMillis == item.createdAtEpochMillis
                    }
                persistAndEmit(updated = updated, droppedIncrement = droppedIncrement)
            }
        }
    }

    private suspend fun updateRetryCountNonCancellable(
        item: QueuedMutation,
        updatedRetry: Int,
    ) {
        withContext(NonCancellable) {
            mutex.withLock {
                val updated =
                    _queue.value.map { existing ->
                        if (existing.id == item.id && existing.createdAtEpochMillis == item.createdAtEpochMillis) {
                            existing.copy(retryCount = updatedRetry)
                        } else {
                            existing
                        }
                    }
                persistAndEmit(updated = updated)
            }
        }
    }

    private suspend fun persistAndEmit(
        updated: List<QueuedMutation>,
        isFlushing: Boolean = _status.value.isFlushing,
        lastFlushed: Long? = _status.value.lastFlushedEpochMillis,
        droppedIncrement: Int = 0,
    ) {
        val promotedQuarantineKey = persistMutations(updated)
        _queue.value = updated
        _status.value =
            _status.value.copy(
                pendingCount = updated.size,
                isFlushing = isFlushing,
                lastFlushedEpochMillis = lastFlushed,
                droppedDeadLetters = _status.value.droppedDeadLetters + droppedIncrement,
                quarantinedStorageKey = promotedQuarantineKey ?: _status.value.quarantinedStorageKey,
            )
    }

    private suspend fun persistMutations(updated: List<QueuedMutation>): String? =
        withContext(ioDispatcher) {
            var promotedQuarantineKey: String? = null
            val pendingRaw = unquarantinedRaw
            if (pendingRaw != null) {
                val retryKey = "$storageKey$QUARANTINE_KEY_SUFFIX${clock.nowEpochMillis()}"
                backingStore.putString(retryKey, pendingRaw)
                pruneQuarantineEntries(keepKey = retryKey)
                unquarantinedRaw = null
                promotedQuarantineKey = retryKey
            }
            if (updated.isEmpty()) {
                backingStore.remove(storageKey)
            } else {
                backingStore.putString(storageKey, json.encodeToString(updated))
            }
            promotedQuarantineKey
        }

    /**
     * Decodes the persisted queue, salvaging every element that still decodes. When the blob is not a
     * JSON array or any element fails to decode, the raw blob is copied to a quarantine key first and
     * [storageKey] is rewritten with salvaged entries (or removed if empty) so subsequent restarts do not
     * duplicate quarantine blobs. If quarantining fails, [storageKey] is left untouched and surfaced in
     * status so later writes retry quarantining before modifying [storageKey].
     */
    @Suppress("ReturnCount")
    private fun loadPersisted(): InitialLoad {
        val raw = backingStore.getString(storageKey) ?: return InitialLoad(emptyList())
        val elements = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
        val decoded =
            elements?.mapNotNull { element ->
                runCatching { json.decodeFromJsonElement(QueuedMutation.serializer(), element) }.getOrNull()
            }
        if (elements != null && decoded != null && decoded.size == elements.size) {
            return InitialLoad(decoded)
        }
        val salvaged = decoded.orEmpty()
        val quarantineKey = "$storageKey$QUARANTINE_KEY_SUFFIX${clock.nowEpochMillis()}"
        val quarantined = runCatching { backingStore.putString(quarantineKey, raw) }.isSuccess
        if (!quarantined) {
            return InitialLoad(
                mutations = salvaged,
                quarantinedKey = storageKey,
                unquarantinedRaw = raw,
            )
        }
        pruneQuarantineEntries(keepKey = quarantineKey)
        runCatching {
            if (salvaged.isEmpty()) {
                backingStore.remove(storageKey)
            } else {
                backingStore.putString(storageKey, json.encodeToString(salvaged))
            }
        }
        return InitialLoad(mutations = salvaged, quarantinedKey = quarantineKey)
    }

    private fun pruneQuarantineEntries(keepKey: String) {
        val prefix = "$storageKey$QUARANTINE_KEY_SUFFIX"
        val corruptKeys =
            runCatching { backingStore.keys() }
                .getOrDefault(emptySet())
                .filter { it.startsWith(prefix) }
        if (corruptKeys.size <= MAX_QUARANTINE_ENTRIES) return
        val sorted =
            corruptKeys.sortedWith(
                compareBy<String>({ it.removePrefix(prefix).toLongOrNull() ?: Long.MIN_VALUE }, { it }),
            )
        val excess = (corruptKeys.size - MAX_QUARANTINE_ENTRIES).coerceAtLeast(0)
        sorted
            .filterNot { it == keepKey }
            .take(excess)
            .forEach { oldKey -> runCatching { backingStore.remove(oldKey) } }
    }

    private class InitialLoad(
        val mutations: List<QueuedMutation>,
        val quarantinedKey: String? = null,
        val unquarantinedRaw: String? = null,
    )

    companion object {
        const val DEFAULT_MAX_QUEUE_SIZE: Int = 500
        const val DEFAULT_MAX_RETRIES: Int = 5
        const val DEFAULT_STORAGE_KEY: String = "abeta_offline_mutation_queue"

        /** Suffix (followed by an epoch-millis timestamp) of the key holding an undecodable queue blob. */
        const val QUARANTINE_KEY_SUFFIX: String = ".corrupt."
    }
}

private val DefaultSyncJson: Json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

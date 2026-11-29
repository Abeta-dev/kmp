package dev.abeta.kmp.state.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.abeta.kmp.core.storage.ObservableKeyValueStore
import dev.abeta.kmp.state.session.createStateLock
import dev.abeta.kmp.state.session.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal const val DEFAULT_DATASTORE_NAMESPACE: String = "abeta_prefs"

/**
 * [ObservableKeyValueStore] adapter backed by official AndroidX [DataStore]`<`[Preferences]`>`.
 *
 * Maintains a thread-safe reactive [MutableStateFlow] snapshot cache so synchronous
 * [getString], [putString], [remove], [clear], [contains], and [keys] calls complete
 * immediately with read-your-own-writes consistency, while serializing every mutation
 * through atomic transactional `dataStore.edit { ... }` writes on [scope] and reflecting
 * external DataStore emissions reactively via [observeKey] and [observeString].
 */
class DataStoreKeyValueStore(
    dataStore: DataStore<Preferences>,
    scope: CoroutineScope,
    private val keyPrefix: String = "",
) : ObservableKeyValueStore {
    private val stateLock = createStateLock()
    private val storeJob = SupervisorJob(scope.coroutineContext[Job])
    private val workerScope = CoroutineScope(scope.coroutineContext + storeJob)
    private val snapshot = MutableStateFlow(DataStoreSnapshot())
    private val writeSignal = Channel<Unit>(capacity = Channel.CONFLATED)

    init {
        storeJob.invokeOnCompletion {
            markDataStoreClosed(stateLock, snapshot, writeSignal)
        }
        val collectorJob =
            workerScope.launch {
                runDataStoreCollector(
                    dataStore = dataStore,
                    keyPrefix = keyPrefix,
                    stateLock = stateLock,
                    snapshot = snapshot,
                )
            }
        collectorJob.invokeOnCompletion {
            markDataStoreClosed(stateLock, snapshot, writeSignal)
        }
        val writerJob =
            workerScope.launch {
                runDataStoreWriter(
                    dataStore = dataStore,
                    keyPrefix = keyPrefix,
                    stateLock = stateLock,
                    snapshot = snapshot,
                    writeSignal = writeSignal,
                )
            }
        writerJob.invokeOnCompletion {
            markDataStoreClosed(stateLock, snapshot, writeSignal)
        }
    }

    override fun getString(key: String): String? = snapshot.value.entries[key]

    override fun putString(
        key: String,
        value: String,
    ) {
        enqueueWrite(DataStoreWriteOp.Put(key, value)) { entries -> entries + (key to value) }
    }

    override fun remove(key: String) {
        enqueueWrite(DataStoreWriteOp.Remove(key)) { entries -> entries - key }
    }

    override fun clear() {
        enqueueWrite(DataStoreWriteOp.Clear) { emptyMap() }
    }

    override fun contains(key: String): Boolean = key in snapshot.value.entries

    override fun keys(): Set<String> = snapshot.value.entries.keys

    override fun observeKey(key: String): Flow<String?> =
        snapshot
            .map { state -> state.entries[key] }
            .distinctUntilChanged()

    /**
     * Reactive stream of string updates for [key], delegating to [observeKey].
     */
    fun observeString(key: String): Flow<String?> = observeKey(key)

    /**
     * Suspends until initial [DataStore] hydration has completed and all previously enqueued
     * mutations have been atomically committed to [dataStore], or until this store closes.
     */
    suspend fun awaitSync() {
        if (!storeJob.isActive) {
            markDataStoreClosed(stateLock, snapshot, writeSignal)
            return
        }
        snapshot.first { state ->
            state.closed || !storeJob.isActive || (state.hydrated && state.pendingWrites == 0)
        }
    }

    /** Stops background synchronization workers and closes the pending write queue. */
    fun close() {
        markDataStoreClosed(stateLock, snapshot, writeSignal)
        storeJob.cancel()
    }

    private fun enqueueWrite(
        operation: DataStoreWriteOp,
        transform: (Map<String, String>) -> Map<String, String>,
    ) {
        var enqueued = false
        stateLock.withLock {
            val current = snapshot.value
            if (!current.closed && storeJob.isActive) {
                val pending = PendingDataStoreWrite(id = current.nextOpId, op = operation)
                snapshot.value =
                    current.copy(
                        entries = transform(current.entries),
                        pendingOps = current.pendingOps + pending,
                        nextOpId = current.nextOpId + 1L,
                    )
                enqueued = true
            }
        }
        if (enqueued) {
            writeSignal.trySend(Unit)
        }
    }
}

/**
 * Creates a platform-native durable [ObservableKeyValueStore] backed by official AndroidX
 * Preferences DataStore isolated under [namespace].
 */
expect fun createDataStoreKeyValueStore(namespace: String = DEFAULT_DATASTORE_NAMESPACE): ObservableKeyValueStore

internal fun sanitizeDataStoreNamespace(namespace: String): String =
    namespace
        .trim()
        .replace(Regex("[^A-Za-z0-9_.-]"), "_")
        .ifBlank { DEFAULT_DATASTORE_NAMESPACE }

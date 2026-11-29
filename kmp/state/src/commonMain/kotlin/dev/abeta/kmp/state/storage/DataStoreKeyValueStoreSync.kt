@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.state.storage

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.abeta.kmp.state.session.StateLock
import dev.abeta.kmp.state.session.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first

internal data class PendingDataStoreWrite(
    val id: Long,
    val op: DataStoreWriteOp,
)

internal data class DataStoreSnapshot(
    val entries: Map<String, String> = emptyMap(),
    val lastPersistedEntries: Map<String, String> = emptyMap(),
    val pendingOps: List<PendingDataStoreWrite> = emptyList(),
    val nextOpId: Long = 1L,
    val hydrated: Boolean = false,
    val closed: Boolean = false,
) {
    val pendingWrites: Int
        get() = pendingOps.size
}

internal sealed interface DataStoreWriteOp {
    data class Put(
        val key: String,
        val value: String,
    ) : DataStoreWriteOp

    data class Remove(
        val key: String,
    ) : DataStoreWriteOp

    data object Clear : DataStoreWriteOp
}

internal fun markDataStoreClosed(
    stateLock: StateLock,
    snapshot: MutableStateFlow<DataStoreSnapshot>,
    writeSignal: Channel<Unit>,
) {
    stateLock.withLock {
        val current = snapshot.value
        if (!current.closed || current.pendingOps.isNotEmpty()) {
            snapshot.value = current.copy(closed = true, pendingOps = emptyList())
        }
    }
    writeSignal.close()
}

internal fun applyPendingDataStoreOps(
    base: Map<String, String>,
    ops: List<PendingDataStoreWrite>,
): Map<String, String> {
    if (ops.isEmpty()) return base
    val merged = base.toMutableMap()
    for (pending in ops) {
        when (val op = pending.op) {
            is DataStoreWriteOp.Put -> merged[op.key] = op.value
            is DataStoreWriteOp.Remove -> merged.remove(op.key)
            DataStoreWriteOp.Clear -> merged.clear()
        }
    }
    return merged.toMap()
}

internal suspend fun runDataStoreCollector(
    dataStore: DataStore<Preferences>,
    keyPrefix: String,
    stateLock: StateLock,
    snapshot: MutableStateFlow<DataStoreSnapshot>,
) {
    dataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }.collect { preferences ->
            val persisted = extractScopedEntries(preferences, keyPrefix)
            stateLock.withLock {
                val current = snapshot.value
                if (!current.closed) {
                    snapshot.value =
                        current.copy(
                            entries = applyPendingDataStoreOps(persisted, current.pendingOps),
                            lastPersistedEntries = persisted,
                            hydrated = true,
                        )
                }
            }
        }
}

internal suspend fun runDataStoreWriter(
    dataStore: DataStore<Preferences>,
    keyPrefix: String,
    stateLock: StateLock,
    snapshot: MutableStateFlow<DataStoreSnapshot>,
    writeSignal: Channel<Unit>,
) {
    for (unused in writeSignal) {
        drainPendingDataStoreWrites(
            dataStore = dataStore,
            keyPrefix = keyPrefix,
            stateLock = stateLock,
            snapshot = snapshot,
        )
    }
}

private suspend fun drainPendingDataStoreWrites(
    dataStore: DataStore<Preferences>,
    keyPrefix: String,
    stateLock: StateLock,
    snapshot: MutableStateFlow<DataStoreSnapshot>,
) {
    while (true) {
        val next =
            stateLock.withLock {
                val current = snapshot.value
                if (current.closed) null else current.pendingOps.firstOrNull()
            } ?: break
        val committed = commitDataStoreWrite(dataStore, keyPrefix, next.op)
        val resynced =
            if (committed != null) {
                extractScopedEntries(committed, keyPrefix)
            } else {
                readCurrentPersistedEntries(dataStore, keyPrefix)
            }
        stateLock.withLock {
            val current = snapshot.value
            if (!current.closed) {
                val remainingOps = current.pendingOps.filterNot { it.id == next.id }
                val authoritative = resynced ?: current.lastPersistedEntries
                snapshot.value =
                    current.copy(
                        entries = applyPendingDataStoreOps(authoritative, remainingOps),
                        lastPersistedEntries = authoritative,
                        pendingOps = remainingOps,
                        hydrated = true,
                    )
            }
        }
    }
}

@Suppress("TooGenericExceptionCaught")
private suspend fun commitDataStoreWrite(
    dataStore: DataStore<Preferences>,
    keyPrefix: String,
    operation: DataStoreWriteOp,
): Preferences? =
    try {
        dataStore.edit { mutablePreferences ->
            applyWriteOperation(mutablePreferences, operation, keyPrefix)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

@Suppress("TooGenericExceptionCaught")
private suspend fun readCurrentPersistedEntries(
    dataStore: DataStore<Preferences>,
    keyPrefix: String,
): Map<String, String>? =
    try {
        extractScopedEntries(dataStore.data.first(), keyPrefix)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

private fun scopedKey(
    keyPrefix: String,
    key: String,
): String = if (keyPrefix.isEmpty()) key else "$keyPrefix:$key"

private fun applyWriteOperation(
    mutablePreferences: MutablePreferences,
    operation: DataStoreWriteOp,
    keyPrefix: String,
) {
    when (operation) {
        is DataStoreWriteOp.Put -> {
            mutablePreferences[stringPreferencesKey(scopedKey(keyPrefix, operation.key))] = operation.value
        }

        is DataStoreWriteOp.Remove -> {
            mutablePreferences.remove(stringPreferencesKey(scopedKey(keyPrefix, operation.key)))
        }

        DataStoreWriteOp.Clear -> {
            if (keyPrefix.isEmpty()) {
                mutablePreferences.clear()
            } else {
                val fullPrefix = "$keyPrefix:"
                val keysToRemove =
                    mutablePreferences
                        .asMap()
                        .keys
                        .filter { prefKey -> prefKey.name.startsWith(fullPrefix) }
                for (prefKey in keysToRemove) {
                    mutablePreferences.remove(prefKey)
                }
            }
        }
    }
}

private fun extractScopedEntries(
    preferences: Preferences,
    keyPrefix: String,
): Map<String, String> {
    val rawMap = preferences.asMap()
    if (rawMap.isEmpty()) return emptyMap()
    val fullPrefix = if (keyPrefix.isEmpty()) "" else "$keyPrefix:"
    return buildMap {
        for ((prefKey, rawValue) in rawMap) {
            val stringValue = rawValue as? String ?: continue
            if (fullPrefix.isEmpty()) {
                put(prefKey.name, stringValue)
            } else if (prefKey.name.startsWith(fullPrefix)) {
                put(prefKey.name.removePrefix(fullPrefix), stringValue)
            }
        }
    }
}

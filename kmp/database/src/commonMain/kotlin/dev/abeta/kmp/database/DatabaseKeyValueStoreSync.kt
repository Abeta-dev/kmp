@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.database

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

internal data class PendingDatabaseWrite(
    val id: Long,
    val op: DatabaseWriteOp,
)

internal data class DatabaseStoreSnapshot(
    val entries: Map<String, String> = emptyMap(),
    val lastPersistedEntries: Map<String, String> = emptyMap(),
    val pendingOps: List<PendingDatabaseWrite> = emptyList(),
    val nextOpId: Long = 1L,
    val hydrated: Boolean = false,
    val closed: Boolean = false,
) {
    val pendingWrites: Int
        get() = pendingOps.size
}

internal sealed interface DatabaseWriteOp {
    data class Put(
        val key: String,
        val value: String,
    ) : DatabaseWriteOp

    data class Remove(
        val key: String,
    ) : DatabaseWriteOp

    data object Clear : DatabaseWriteOp
}

internal fun markDatabaseStoreClosed(
    stateLock: DatabaseLock,
    snapshot: MutableStateFlow<DatabaseStoreSnapshot>,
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

internal fun applyPendingDatabaseOps(
    base: Map<String, String>,
    ops: List<PendingDatabaseWrite>,
): Map<String, String> {
    if (ops.isEmpty()) return base
    val merged = base.toMutableMap()
    for (pending in ops) {
        when (val op = pending.op) {
            is DatabaseWriteOp.Put -> merged[op.key] = op.value
            is DatabaseWriteOp.Remove -> merged.remove(op.key)
            DatabaseWriteOp.Clear -> merged.clear()
        }
    }
    return merged.toMap()
}

internal suspend fun runDatabaseSyncLoop(
    database: AbetaLocalDatabase,
    namespace: String,
    stateLock: DatabaseLock,
    snapshot: MutableStateFlow<DatabaseStoreSnapshot>,
    writeSignal: Channel<Unit>,
) {
    val persisted = readNamespaceEntries(database, namespace).toMutableMap()
    stateLock.withLock {
        val current = snapshot.value
        if (!current.closed) {
            val persistedCopy = persisted.toMap()
            snapshot.value =
                current.copy(
                    entries = applyPendingDatabaseOps(persistedCopy, current.pendingOps),
                    lastPersistedEntries = persistedCopy,
                    hydrated = true,
                )
        }
    }
    for (unused in writeSignal) {
        drainPendingDatabaseWrites(
            database = database,
            namespace = namespace,
            stateLock = stateLock,
            snapshot = snapshot,
            persisted = persisted,
        )
    }
}

private suspend fun drainPendingDatabaseWrites(
    database: AbetaLocalDatabase,
    namespace: String,
    stateLock: DatabaseLock,
    snapshot: MutableStateFlow<DatabaseStoreSnapshot>,
    persisted: MutableMap<String, String>,
) {
    while (true) {
        val next =
            stateLock.withLock {
                val current = snapshot.value
                if (current.closed) null else current.pendingOps.firstOrNull()
            } ?: break
        val committed = applyDatabaseWrite(database, namespace, next.op, persisted)
        val authoritative =
            if (committed) {
                persisted.toMap()
            } else {
                val refreshed = readNamespaceEntries(database, namespace)
                persisted.clear()
                persisted.putAll(refreshed)
                refreshed
            }
        stateLock.withLock {
            val current = snapshot.value
            if (!current.closed) {
                val remainingOps = current.pendingOps.filterNot { it.id == next.id }
                snapshot.value =
                    current.copy(
                        entries = applyPendingDatabaseOps(authoritative, remainingOps),
                        lastPersistedEntries = authoritative,
                        pendingOps = remainingOps,
                        hydrated = true,
                    )
            }
        }
    }
}

@Suppress("TooGenericExceptionCaught")
private suspend fun readNamespaceEntries(
    database: AbetaLocalDatabase,
    namespace: String,
): Map<String, String> =
    try {
        val keys = database.listKeys(namespace)
        buildMap(keys.size) {
            for (key in keys) {
                database.getValue(namespace = namespace, key = key)?.let { value ->
                    put(key, value)
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        emptyMap()
    }

@Suppress("TooGenericExceptionCaught")
private suspend fun applyDatabaseWrite(
    database: AbetaLocalDatabase,
    namespace: String,
    operation: DatabaseWriteOp,
    persisted: MutableMap<String, String>,
): Boolean =
    try {
        when (operation) {
            is DatabaseWriteOp.Put -> {
                database.putValue(namespace = namespace, key = operation.key, value = operation.value)
                persisted[operation.key] = operation.value
            }

            is DatabaseWriteOp.Remove -> {
                database.removeValue(namespace = namespace, key = operation.key)
                persisted.remove(operation.key)
            }

            DatabaseWriteOp.Clear -> {
                database.clearNamespace(namespace = namespace)
                persisted.clear()
            }
        }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        false
    }

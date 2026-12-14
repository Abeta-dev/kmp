package dev.abeta.kmp.state.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire-compatible entity envelope for deterministic bidirectional Last-Write-Wins (LWW) delta sync.
 *
 * JSON field names align 1:1 with snake_case delta-sync wire contracts.
 */
@Serializable
data class SyncEntityEnvelope(
    @SerialName("sync_id")
    val syncId: String,
    @SerialName("entity_type")
    val entityType: String,
    @SerialName("payload_json")
    val payloadJson: String,
    @SerialName("updated_at_ms")
    val updatedAtMs: Long,
    val deleted: Boolean = false,
    @SerialName("origin_device_id")
    val originDeviceId: String = "",
)

/**
 * Counters summarizing how incoming envelopes were classified during [BidirectionalLwwSyncEngine.merge].
 */
@Serializable
data class LwwMergeStats(
    @SerialName("accepted_incoming")
    val acceptedIncoming: Int,
    val deduped: Int,
    @SerialName("kept_local")
    val keptLocal: Int,
    val rejected: Int,
)

/**
 * Deterministic output of [BidirectionalLwwSyncEngine.merge], including the merged snapshot,
 * echo-suppressed outgoing deltas for the syncing peer, updated cursor, and merge statistics.
 */
@Serializable
data class BidirectionalLwwMergeResult(
    val merged: Map<String, SyncEntityEnvelope>,
    val outgoing: List<SyncEntityEnvelope>,
    @SerialName("next_cursor_ms")
    val nextCursorMs: Long,
    val stats: LwwMergeStats,
)

/**
 * Pure multiplatform deterministic Last-Write-Wins (LWW) bidirectional delta-sync engine.
 *
 * Conflict resolution precedence (strict total order guaranteeing commutative peer convergence):
 * 1. Higher [SyncEntityEnvelope.updatedAtMs] wins.
 * 2. On exact timestamp tie, [SyncEntityEnvelope.deleted] `== true` wins to prevent zombie resurrection.
 * 3. On remaining tie, lexicographically higher [SyncEntityEnvelope.originDeviceId] wins.
 * 4. On final tie (e.g., equal or blank device IDs), lexicographically higher
 *    [SyncEntityEnvelope.entityType] then [SyncEntityEnvelope.payloadJson] wins.
 */
object BidirectionalLwwSyncEngine {
    /**
     * Merges [incoming] envelopes from [deviceId] into [local] using deterministic LWW conflict
     * resolution, computes echo-suppressed [BidirectionalLwwMergeResult.outgoing] deltas newer than
     * [sinceCursorMs], and advances [BidirectionalLwwMergeResult.nextCursorMs].
     *
     * When [allowedEntityTypes] is non-empty, incoming envelopes whose [SyncEntityEnvelope.entityType]
     * is not in [allowedEntityTypes] are rejected and counted in [LwwMergeStats.rejected].
     */
    fun merge(
        local: Map<String, SyncEntityEnvelope>,
        incoming: List<SyncEntityEnvelope>,
        deviceId: String,
        sinceCursorMs: Long,
        allowedEntityTypes: Set<String> = emptySet(),
    ): BidirectionalLwwMergeResult {
        val merged = LinkedHashMap<String, SyncEntityEnvelope>(local)
        val counters = MutableMergeCounters()

        for (envelope in incoming) {
            applyIncomingEnvelope(
                merged = merged,
                envelope = envelope,
                allowedEntityTypes = allowedEntityTypes,
                counters = counters,
            )
        }

        val outgoing =
            merged.values
                .filter { record ->
                    val isEcho = deviceId.isNotBlank() && record.originDeviceId == deviceId
                    record.updatedAtMs > sinceCursorMs && !isEcho
                }.sortedWith(compareBy<SyncEntityEnvelope>({ it.updatedAtMs }, { it.syncId }))

        val maxUpdatedMs = merged.values.maxOfOrNull { it.updatedAtMs } ?: sinceCursorMs
        val nextCursorMs = maxOf(sinceCursorMs, maxUpdatedMs)

        return BidirectionalLwwMergeResult(
            merged = merged.toMap(),
            outgoing = outgoing,
            nextCursorMs = nextCursorMs,
            stats = counters.toStats(),
        )
    }

    /**
     * Returns a copy of [records] with deleted tombstones strictly older than [olderThanMs] removed.
     * Non-deleted live records are always preserved regardless of timestamp.
     */
    fun pruneTombstones(
        records: Map<String, SyncEntityEnvelope>,
        olderThanMs: Long,
    ): Map<String, SyncEntityEnvelope> =
        records.filterValues { record ->
            !(record.deleted && record.updatedAtMs < olderThanMs)
        }

    private fun applyIncomingEnvelope(
        merged: MutableMap<String, SyncEntityEnvelope>,
        envelope: SyncEntityEnvelope,
        allowedEntityTypes: Set<String>,
        counters: MutableMergeCounters,
    ) {
        if (!isValidIncoming(envelope, allowedEntityTypes)) {
            counters.rejected++
            return
        }

        val existing = merged[envelope.syncId]
        if (existing == null) {
            merged[envelope.syncId] = envelope
            counters.acceptedIncoming++
            return
        }

        val precedence = comparePrecedence(incoming = envelope, existing = existing)
        when {
            precedence > 0 -> {
                merged[envelope.syncId] = envelope
                counters.acceptedIncoming++
            }

            precedence < 0 -> {
                counters.keptLocal++
            }

            existing == envelope -> {
                counters.deduped++
            }

            else -> {
                counters.keptLocal++
            }
        }
    }

    private fun isValidIncoming(
        envelope: SyncEntityEnvelope,
        allowedEntityTypes: Set<String>,
    ): Boolean =
        envelope.syncId.isNotBlank() &&
            envelope.entityType.isNotBlank() &&
            envelope.updatedAtMs >= 0L &&
            (allowedEntityTypes.isEmpty() || envelope.entityType in allowedEntityTypes)

    private fun comparePrecedence(
        incoming: SyncEntityEnvelope,
        existing: SyncEntityEnvelope,
    ): Int {
        val timestampCmp = incoming.updatedAtMs.compareTo(existing.updatedAtMs)
        val originCmp = incoming.originDeviceId.compareTo(existing.originDeviceId)
        val entityTypeCmp = incoming.entityType.compareTo(existing.entityType)
        return when {
            timestampCmp != 0 -> timestampCmp
            incoming.deleted != existing.deleted -> if (incoming.deleted) 1 else -1
            originCmp != 0 -> originCmp
            entityTypeCmp != 0 -> entityTypeCmp
            else -> incoming.payloadJson.compareTo(existing.payloadJson)
        }
    }

    private class MutableMergeCounters {
        var acceptedIncoming: Int = 0
        var deduped: Int = 0
        var keptLocal: Int = 0
        var rejected: Int = 0

        fun toStats(): LwwMergeStats =
            LwwMergeStats(
                acceptedIncoming = acceptedIncoming,
                deduped = deduped,
                keptLocal = keptLocal,
                rejected = rejected,
            )
    }
}

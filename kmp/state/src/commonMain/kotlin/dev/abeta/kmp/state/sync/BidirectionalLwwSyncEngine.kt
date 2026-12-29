package dev.abeta.kmp.state.sync

import dev.abeta.kmp.core.time.SystemClock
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
    val clamped: Int = 0,
) {
    @Deprecated(message = "Binary compatibility constructor", level = DeprecationLevel.HIDDEN)
    constructor(
        acceptedIncoming: Int,
        deduped: Int,
        keptLocal: Int,
        rejected: Int,
    ) : this(
        acceptedIncoming = acceptedIncoming,
        deduped = deduped,
        keptLocal = keptLocal,
        rejected = rejected,
        clamped = 0,
    )

    @Deprecated(message = "Binary compatibility copy", level = DeprecationLevel.HIDDEN)
    fun copy(
        acceptedIncoming: Int = this.acceptedIncoming,
        deduped: Int = this.deduped,
        keptLocal: Int = this.keptLocal,
        rejected: Int = this.rejected,
    ): LwwMergeStats =
        copy(
            acceptedIncoming = acceptedIncoming,
            deduped = deduped,
            keptLocal = keptLocal,
            rejected = rejected,
            clamped = this.clamped,
        )
}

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
) {
    /** Convenience count of incoming envelopes whose timestamps were clamped during merge. */
    val clampedCount: Int
        get() = stats.clamped
}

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
     * Default maximum forward clock skew (5 minutes) permitted on incoming
     * [SyncEntityEnvelope.updatedAtMs] values before clamping against `nowEpochMs`.
     */
    const val DEFAULT_MAX_CLOCK_SKEW_MS: Long = 300_000L

    @Deprecated(message = "Binary compatibility overload", level = DeprecationLevel.HIDDEN)
    fun merge(
        local: Map<String, SyncEntityEnvelope>,
        incoming: List<SyncEntityEnvelope>,
        deviceId: String,
        sinceCursorMs: Long,
        allowedEntityTypes: Set<String> = emptySet(),
    ): BidirectionalLwwMergeResult =
        merge(
            local = local,
            incoming = incoming,
            deviceId = deviceId,
            sinceCursorMs = sinceCursorMs,
            allowedEntityTypes = allowedEntityTypes,
            nowEpochMs = SystemClock().nowEpochMillis(),
            maxClockSkewMs = DEFAULT_MAX_CLOCK_SKEW_MS,
            stampOriginDeviceId = true,
        )

    /**
     * Merges [incoming] envelopes from [deviceId] into [local] using deterministic LWW conflict
     * resolution, computes echo-suppressed [BidirectionalLwwMergeResult.outgoing] deltas newer than
     * [sinceCursorMs], and advances [BidirectionalLwwMergeResult.nextCursorMs].
     *
     * When [allowedEntityTypes] is non-empty, incoming envelopes whose [SyncEntityEnvelope.entityType]
     * is not in [allowedEntityTypes] are rejected and counted in [LwwMergeStats.rejected].
     *
     * When [maxClockSkewMs] is positive (default [DEFAULT_MAX_CLOCK_SKEW_MS]), incoming timestamps
     * greater than `nowEpochMs + maxClockSkewMs` (with [nowEpochMs] defaulting to
     * [SystemClock.nowEpochMillis]) are clamped down to that ceiling (floored at `0L`, counted in
     * both [LwwMergeStats.clamped] and [BidirectionalLwwMergeResult.clampedCount]) prior to
     * conflict resolution so a peer with a far-future clock cannot win conflicts or poison
     * [BidirectionalLwwMergeResult.nextCursorMs]. Pass `maxClockSkewMs <= 0L` to disable clamping.
     *
     * When [stampOriginDeviceId] is `true` (the default; open go-libs PR #129 proposes the same default
     * for `deltasync`) and [deviceId] is non-blank, valid incoming envelopes have their
     * [SyncEntityEnvelope.originDeviceId] stamped to [deviceId] prior to conflict resolution so peers
     * cannot spoof another device identity to win ties or bypass echo suppression. Pass `false` only
     * when relaying records from a trusted peer that already set [SyncEntityEnvelope.originDeviceId].
     */
    @Suppress("LongParameterList")
    fun merge(
        local: Map<String, SyncEntityEnvelope>,
        incoming: List<SyncEntityEnvelope>,
        deviceId: String,
        sinceCursorMs: Long,
        allowedEntityTypes: Set<String> = emptySet(),
        nowEpochMs: Long = SystemClock().nowEpochMillis(),
        maxClockSkewMs: Long = DEFAULT_MAX_CLOCK_SKEW_MS,
        stampOriginDeviceId: Boolean = true,
    ): BidirectionalLwwMergeResult {
        val merged = LinkedHashMap<String, SyncEntityEnvelope>(local)
        val counters = MutableMergeCounters()
        val policy =
            MergeNormalizationPolicy(
                maxAllowedTimestampMs = computeMaxAllowedTimestampMs(nowEpochMs, maxClockSkewMs),
                stampedOriginDeviceId = deviceId.takeIf { stampOriginDeviceId && it.isNotBlank() },
            )

        for (envelope in incoming) {
            applyIncomingEnvelope(
                merged = merged,
                envelope = envelope,
                allowedEntityTypes = allowedEntityTypes,
                policy = policy,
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
        val stats = counters.toStats()

        return BidirectionalLwwMergeResult(
            merged = merged.toMap(),
            outgoing = outgoing,
            nextCursorMs = nextCursorMs,
            stats = stats,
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
        policy: MergeNormalizationPolicy,
        counters: MutableMergeCounters,
    ) {
        if (!isValidIncoming(envelope, allowedEntityTypes)) {
            counters.rejected++
            return
        }

        val normalized = normalizeIncoming(envelope, policy, counters)
        val existing = merged[normalized.syncId]
        if (existing == null) {
            merged[normalized.syncId] = normalized
            counters.acceptedIncoming++
            return
        }

        val precedence = comparePrecedence(incoming = normalized, existing = existing)
        when {
            precedence > 0 -> {
                merged[normalized.syncId] = normalized
                counters.acceptedIncoming++
            }

            precedence < 0 -> {
                counters.keptLocal++
            }

            existing == normalized -> {
                counters.deduped++
            }

            else -> {
                counters.keptLocal++
            }
        }
    }

    private fun normalizeIncoming(
        envelope: SyncEntityEnvelope,
        policy: MergeNormalizationPolicy,
        counters: MutableMergeCounters,
    ): SyncEntityEnvelope {
        val clampedTimestamp =
            if (policy.maxAllowedTimestampMs != null && envelope.updatedAtMs > policy.maxAllowedTimestampMs) {
                counters.clamped++
                policy.maxAllowedTimestampMs
            } else {
                envelope.updatedAtMs
            }
        val resolvedOrigin = policy.stampedOriginDeviceId ?: envelope.originDeviceId
        return if (clampedTimestamp == envelope.updatedAtMs && resolvedOrigin == envelope.originDeviceId) {
            envelope
        } else {
            envelope.copy(updatedAtMs = clampedTimestamp, originDeviceId = resolvedOrigin)
        }
    }

    private fun computeMaxAllowedTimestampMs(
        nowEpochMs: Long,
        maxClockSkewMs: Long,
    ): Long? {
        if (maxClockSkewMs <= 0L) {
            return null
        }
        val ceiling =
            if (nowEpochMs > Long.MAX_VALUE - maxClockSkewMs) {
                Long.MAX_VALUE
            } else {
                nowEpochMs + maxClockSkewMs
            }
        return ceiling.coerceAtLeast(0L)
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

    private data class MergeNormalizationPolicy(
        val maxAllowedTimestampMs: Long?,
        val stampedOriginDeviceId: String?,
    )

    private class MutableMergeCounters {
        var acceptedIncoming: Int = 0
        var deduped: Int = 0
        var keptLocal: Int = 0
        var rejected: Int = 0
        var clamped: Int = 0

        fun toStats(): LwwMergeStats =
            LwwMergeStats(
                acceptedIncoming = acceptedIncoming,
                deduped = deduped,
                keptLocal = keptLocal,
                rejected = rejected,
                clamped = clamped,
            )
    }
}

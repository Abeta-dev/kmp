package dev.abeta.kmp.state.sync

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BidirectionalLwwSyncEngineTest {
    @Test
    fun mergeAppliesHigherTimestampWinsInBothDirections() {
        val localOld =
            SyncEntityEnvelope(
                syncId = "item-1",
                entityType = "note",
                payloadJson = """{"title":"old"}""",
                updatedAtMs = 1_000L,
                originDeviceId = "dev-a",
            )
        val localNew =
            SyncEntityEnvelope(
                syncId = "item-2",
                entityType = "note",
                payloadJson = """{"title":"newer-local"}""",
                updatedAtMs = 3_000L,
                originDeviceId = "dev-a",
            )
        val incomingNewer =
            SyncEntityEnvelope(
                syncId = "item-1",
                entityType = "note",
                payloadJson = """{"title":"newer-remote"}""",
                updatedAtMs = 2_000L,
                originDeviceId = "dev-b",
            )
        val incomingStale =
            SyncEntityEnvelope(
                syncId = "item-2",
                entityType = "note",
                payloadJson = """{"title":"stale-remote"}""",
                updatedAtMs = 2_500L,
                originDeviceId = "dev-b",
            )
        val incomingBrandNew =
            SyncEntityEnvelope(
                syncId = "item-3",
                entityType = "note",
                payloadJson = """{"title":"brand-new"}""",
                updatedAtMs = 4_000L,
                originDeviceId = "dev-b",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("item-1" to localOld, "item-2" to localNew),
                incoming = listOf(incomingNewer, incomingStale, incomingBrandNew),
                deviceId = "dev-b",
                sinceCursorMs = 1_500L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )

        assertEquals(incomingNewer, result.merged["item-1"])
        assertEquals(localNew, result.merged["item-2"])
        assertEquals(incomingBrandNew, result.merged["item-3"])
        assertEquals(LwwMergeStats(acceptedIncoming = 2, deduped = 0, keptLocal = 1, rejected = 0), result.stats)
        assertEquals(4_000L, result.nextCursorMs)
        // Echo suppression excludes dev-b records; item-2 (dev-a, 3000 > 1500) is sent out.
        assertEquals(listOf(localNew), result.outgoing)
    }

    @Test
    fun mergePreventsZombieResurrectionOnExactTimestampTie() {
        val localLive =
            SyncEntityEnvelope(
                syncId = "e-1",
                entityType = "task",
                payloadJson = """{"done":false}""",
                updatedAtMs = 5_000L,
                deleted = false,
                originDeviceId = "dev-z",
            )
        val incomingTombstone =
            SyncEntityEnvelope(
                syncId = "e-1",
                entityType = "task",
                payloadJson = "{}",
                updatedAtMs = 5_000L,
                deleted = true,
                originDeviceId = "dev-a",
            )
        val localTombstone =
            SyncEntityEnvelope(
                syncId = "e-2",
                entityType = "task",
                payloadJson = "{}",
                updatedAtMs = 5_000L,
                deleted = true,
                originDeviceId = "dev-a",
            )
        val incomingLiveAttempt =
            SyncEntityEnvelope(
                syncId = "e-2",
                entityType = "task",
                payloadJson = """{"done":true}""",
                updatedAtMs = 5_000L,
                deleted = false,
                originDeviceId = "dev-z",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("e-1" to localLive, "e-2" to localTombstone),
                incoming = listOf(incomingTombstone, incomingLiveAttempt),
                deviceId = "dev-sync",
                sinceCursorMs = 0L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )

        assertTrue(result.merged.getValue("e-1").deleted)
        assertTrue(result.merged.getValue("e-2").deleted)
        assertEquals(LwwMergeStats(acceptedIncoming = 1, deduped = 0, keptLocal = 1, rejected = 0), result.stats)
    }

    @Test
    fun mergeBreaksRemainingTiesByLexicographicallyHigherOriginDeviceId() {
        val localLowDevice =
            SyncEntityEnvelope(
                syncId = "k-1",
                entityType = "note",
                payloadJson = """{"v":"a"}""",
                updatedAtMs = 7_000L,
                originDeviceId = "dev-alpha",
            )
        val incomingHighDevice =
            SyncEntityEnvelope(
                syncId = "k-1",
                entityType = "note",
                payloadJson = """{"v":"b"}""",
                updatedAtMs = 7_000L,
                originDeviceId = "dev-omega",
            )
        val localHighDevice =
            SyncEntityEnvelope(
                syncId = "k-2",
                entityType = "note",
                payloadJson = """{"v":"z"}""",
                updatedAtMs = 7_000L,
                originDeviceId = "dev-zeta",
            )
        val incomingLowDevice =
            SyncEntityEnvelope(
                syncId = "k-2",
                entityType = "note",
                payloadJson = """{"v":"a"}""",
                updatedAtMs = 7_000L,
                originDeviceId = "dev-alpha",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("k-1" to localLowDevice, "k-2" to localHighDevice),
                incoming = listOf(incomingHighDevice, incomingLowDevice),
                deviceId = "dev-peer",
                sinceCursorMs = 0L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )

        assertEquals(incomingHighDevice, result.merged["k-1"])
        assertEquals(localHighDevice, result.merged["k-2"])
        assertEquals(LwwMergeStats(acceptedIncoming = 1, deduped = 0, keptLocal = 1, rejected = 0), result.stats)
    }

    @Test
    fun mergeDeduplicatesIdenticalEnvelopesAndRejectsInvalidOrDisallowedTypes() {
        val existing =
            SyncEntityEnvelope(
                syncId = "n-1",
                entityType = "note",
                payloadJson = """{"body":"hi"}""",
                updatedAtMs = 1_000L,
                originDeviceId = "dev-1",
            )
        val disallowed =
            SyncEntityEnvelope(
                syncId = "s-1",
                entityType = "secret_internal",
                payloadJson = "{}",
                updatedAtMs = 2_000L,
                originDeviceId = "dev-2",
            )
        val blankSyncId =
            SyncEntityEnvelope(
                syncId = "   ",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 2_000L,
                originDeviceId = "dev-2",
            )
        val negativeTs =
            SyncEntityEnvelope(
                syncId = "n-2",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = -1L,
                originDeviceId = "dev-2",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("n-1" to existing),
                incoming = listOf(existing, disallowed, blankSyncId, negativeTs),
                deviceId = "dev-2",
                sinceCursorMs = 1_500L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
                allowedEntityTypes = setOf("note", "task"),
            )

        assertEquals(1, result.merged.size)
        assertEquals(LwwMergeStats(acceptedIncoming = 0, deduped = 1, keptLocal = 0, rejected = 3), result.stats)
        assertEquals(1_500L, result.nextCursorMs)
        assertTrue(result.outgoing.isEmpty())
    }

    @Test
    fun mergeSortsOutgoingByUpdatedAtThenSyncIdAndSuppressesEchoes() {
        val recB =
            SyncEntityEnvelope(
                syncId = "b-id",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 2_000L,
                originDeviceId = "dev-other",
            )
        val recA =
            SyncEntityEnvelope(
                syncId = "a-id",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 2_000L,
                originDeviceId = "dev-other",
            )
        val recEcho =
            SyncEntityEnvelope(
                syncId = "c-echo",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 2_500L,
                originDeviceId = "dev-self",
            )
        val recEarlier =
            SyncEntityEnvelope(
                syncId = "z-early",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 1_200L,
                originDeviceId = "dev-other",
            )
        val recAtCursor =
            SyncEntityEnvelope(
                syncId = "cursor-eq",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 1_000L,
                originDeviceId = "dev-other",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local =
                    mapOf(
                        recB.syncId to recB,
                        recA.syncId to recA,
                        recEcho.syncId to recEcho,
                        recEarlier.syncId to recEarlier,
                        recAtCursor.syncId to recAtCursor,
                    ),
                incoming = emptyList(),
                deviceId = "dev-self",
                sinceCursorMs = 1_000L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )

        assertEquals(listOf("z-early", "a-id", "b-id"), result.outgoing.map { it.syncId })
        assertEquals(2_500L, result.nextCursorMs)
    }

    @Test
    fun mergeDoesNotSuppressDefaultOriginRecordsWhenDeviceIdIsBlank() {
        val record =
            SyncEntityEnvelope(
                syncId = "anon-1",
                entityType = "note",
                payloadJson = """{"title":"local"}""",
                updatedAtMs = 2_000L,
                originDeviceId = "",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf(record.syncId to record),
                incoming = emptyList(),
                deviceId = "",
                sinceCursorMs = 1_000L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )

        assertEquals(listOf(record), result.outgoing)
    }

    @Test
    fun pruneTombstonesRemovesOnlyDeletedRecordsStrictlyOlderThanCutoff() {
        val oldLive =
            SyncEntityEnvelope(
                syncId = "live-old",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 100L,
                deleted = false,
            )
        val oldTombstone =
            SyncEntityEnvelope(
                syncId = "dead-old",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 999L,
                deleted = true,
            )
        val boundaryTombstone =
            SyncEntityEnvelope(
                syncId = "dead-boundary",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 1_000L,
                deleted = true,
            )
        val recentTombstone =
            SyncEntityEnvelope(
                syncId = "dead-recent",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = 2_000L,
                deleted = true,
            )

        val pruned =
            BidirectionalLwwSyncEngine.pruneTombstones(
                records =
                    mapOf(
                        oldLive.syncId to oldLive,
                        oldTombstone.syncId to oldTombstone,
                        boundaryTombstone.syncId to boundaryTombstone,
                        recentTombstone.syncId to recentTombstone,
                    ),
                olderThanMs = 1_000L,
            )

        assertEquals(setOf("live-old", "dead-boundary", "dead-recent"), pruned.keys)
        assertFalse("dead-old" in pruned)
    }

    @Test
    fun syncEnvelopeSerializesWithSnakeCaseWireKeys() {
        val json = Json { encodeDefaults = true }
        val envelope =
            SyncEntityEnvelope(
                syncId = "sync-42",
                entityType = "reminder",
                payloadJson = """{"ok":true}""",
                updatedAtMs = 9_876L,
                deleted = true,
                originDeviceId = "ios-1",
            )

        val encoded = json.encodeToString(SyncEntityEnvelope.serializer(), envelope)
        assertTrue(encoded.contains("\"sync_id\":\"sync-42\""))
        assertTrue(encoded.contains("\"entity_type\":\"reminder\""))
        assertTrue(encoded.contains("\"payload_json\""))
        assertTrue(encoded.contains("\"updated_at_ms\":9876"))
        assertTrue(encoded.contains("\"origin_device_id\":\"ios-1\""))

        val decoded = json.decodeFromString(SyncEntityEnvelope.serializer(), encoded)
        assertEquals(envelope, decoded)
    }

    @Test
    fun mergeConvergesCommutativelyWhenTimestampDeletedAndOriginDeviceTie() {
        val peerARecord =
            SyncEntityEnvelope(
                syncId = "shared-1",
                entityType = "note",
                payloadJson = """{"v":1}""",
                updatedAtMs = 9_000L,
                deleted = false,
                originDeviceId = "",
            )
        val peerBRecord =
            SyncEntityEnvelope(
                syncId = "shared-1",
                entityType = "note",
                payloadJson = """{"v":2}""",
                updatedAtMs = 9_000L,
                deleted = false,
                originDeviceId = "",
            )

        val mergeOnA =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf(peerARecord.syncId to peerARecord),
                incoming = listOf(peerBRecord),
                deviceId = "peer-b",
                sinceCursorMs = 0L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )
        val mergeOnB =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf(peerBRecord.syncId to peerBRecord),
                incoming = listOf(peerARecord),
                deviceId = "peer-a",
                sinceCursorMs = 0L,
                // Trusted-relay semantics: keep the per-record origins these LWW cases exercise.
                stampOriginDeviceId = false,
            )

        assertEquals(peerBRecord, mergeOnA.merged["shared-1"])
        assertEquals(peerBRecord, mergeOnB.merged["shared-1"])
        assertEquals(mergeOnA.merged, mergeOnB.merged)
    }
}

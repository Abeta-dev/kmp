package dev.abeta.kmp.state.sync

import dev.abeta.kmp.core.time.SystemClock
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BidirectionalLwwClockSkewAndOriginTest {
    @Test
    fun mergeClampsFarFutureTimestampsAndPreventsCursorPoisoning() {
        val nowMs = 1_000_000_000L
        val skewMs = 60_000L
        val ceiling = nowMs + skewMs
        val localHonest =
            SyncEntityEnvelope("a", "note", """{"v":"honest"}""", nowMs - 10L, originDeviceId = "dev-a")
        val incomingFarFuture =
            SyncEntityEnvelope(
                syncId = "a",
                entityType = "note",
                payloadJson = """{"v":"future"}""",
                updatedAtMs = nowMs + 31_536_000_000L,
                originDeviceId = "dev-skewed",
            )
        val incomingWithinSkew =
            SyncEntityEnvelope("b", "note", """{"v":"within"}""", nowMs + 1_000L, originDeviceId = "dev-b")

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("a" to localHonest),
                incoming = listOf(incomingFarFuture, incomingWithinSkew),
                deviceId = "dev-skewed",
                sinceCursorMs = 0L,
                nowEpochMs = nowMs,
                maxClockSkewMs = skewMs,
            )

        assertEquals(1, result.clampedCount)
        assertEquals(1, result.stats.clamped)
        assertEquals(ceiling, result.merged.getValue("a").updatedAtMs)
        assertEquals(nowMs + 1_000L, result.merged.getValue("b").updatedAtMs)
        assertEquals(ceiling, result.nextCursorMs)

        // A later honest edit after the clamp ceiling cleanly supersedes the clamped record.
        val laterHonest =
            SyncEntityEnvelope("a", "note", """{"v":"recovered"}""", ceiling + 1L, originDeviceId = "dev-a")
        val recovery =
            BidirectionalLwwSyncEngine.merge(
                local = result.merged,
                incoming = listOf(laterHonest),
                deviceId = "dev-a",
                sinceCursorMs = 0L,
                nowEpochMs = ceiling + 5L,
            )
        assertEquals("""{"v":"recovered"}""", recovery.merged.getValue("a").payloadJson)
        assertEquals(0, recovery.clampedCount)
    }

    @Test
    fun mergeAppliesDefaultFiveMinuteSkewAndDisablesWhenSkewNonPositive() {
        assertEquals(300_000L, BidirectionalLwwSyncEngine.DEFAULT_MAX_CLOCK_SKEW_MS)

        val nowMs = 5_000_000L
        val farFuture = nowMs + 86_400_000L
        val record =
            SyncEntityEnvelope(
                syncId = "skew-1",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = farFuture,
                originDeviceId = "dev-1",
            )

        val defaultSkewResult =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(record),
                deviceId = "dev-1",
                sinceCursorMs = 0L,
                nowEpochMs = nowMs,
            )
        assertEquals(1, defaultSkewResult.clampedCount)
        assertEquals(
            nowMs + BidirectionalLwwSyncEngine.DEFAULT_MAX_CLOCK_SKEW_MS,
            defaultSkewResult.merged.getValue("skew-1").updatedAtMs,
        )

        val disabledByZeroSkew =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(record),
                deviceId = "dev-1",
                sinceCursorMs = 0L,
                nowEpochMs = nowMs,
                maxClockSkewMs = 0L,
            )
        assertEquals(0, disabledByZeroSkew.clampedCount)
        assertEquals(farFuture, disabledByZeroSkew.merged.getValue("skew-1").updatedAtMs)

        val disabledByNegativeSkew =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(record),
                deviceId = "dev-1",
                sinceCursorMs = 0L,
                nowEpochMs = nowMs,
                maxClockSkewMs = -1L,
            )
        assertEquals(0, disabledByNegativeSkew.clampedCount)
        assertEquals(farFuture, disabledByNegativeSkew.merged.getValue("skew-1").updatedAtMs)
    }

    @Test
    fun mergeDefaultsToSystemClockFailSafeWhenNowEpochMsOmitted() {
        val beforeCallMs = SystemClock().nowEpochMillis()
        val futureRelativeToNow =
            SyncEntityEnvelope(
                syncId = "skew-system-clock",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = beforeCallMs + 86_400_000L,
                originDeviceId = "dev-skew",
            )
        val systemClockResult =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(futureRelativeToNow),
                deviceId = "dev-skew",
                sinceCursorMs = 0L,
                maxClockSkewMs = 60_000L,
            )
        val afterCallMs = SystemClock().nowEpochMillis()

        assertEquals(1, systemClockResult.clampedCount)
        assertEquals(1, systemClockResult.stats.clamped)
        val clampedTs = systemClockResult.merged.getValue("skew-system-clock").updatedAtMs
        assertTrue(clampedTs in (beforeCallMs + 60_000L)..(afterCallMs + 60_000L))
    }

    @Test
    fun mergeFloorsNegativeNowCeilingAtZeroAndLetsLocalWinWhenClampedIncomingLosesConflict() {
        val incomingNegativeNow =
            SyncEntityEnvelope(
                syncId = "neg-floor",
                entityType = "note",
                payloadJson = """{"v":"clamped"}""",
                updatedAtMs = 500L,
                originDeviceId = "dev-peer",
            )
        val floored =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(incomingNegativeNow),
                deviceId = "dev-peer",
                sinceCursorMs = 0L,
                nowEpochMs = -500_000L,
                maxClockSkewMs = 100_000L,
            )
        assertEquals(1, floored.stats.clamped)
        assertEquals(1, floored.clampedCount)
        assertEquals(0L, floored.merged.getValue("neg-floor").updatedAtMs)

        // Clamped incoming timestamp drops below existing local timestamp and loses conflict.
        val nowMs = 1_000_000L
        val localHigher =
            SyncEntityEnvelope(
                syncId = "conflict-1",
                entityType = "note",
                payloadJson = """{"v":"local-wins"}""",
                updatedAtMs = nowMs + 120_000L,
                originDeviceId = "dev-local",
            )
        val incomingSpoofedFuture =
            SyncEntityEnvelope(
                syncId = "conflict-1",
                entityType = "note",
                payloadJson = """{"v":"future-loses"}""",
                updatedAtMs = nowMs + 9_999_999L,
                originDeviceId = "dev-peer",
            )
        val conflict =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("conflict-1" to localHigher),
                incoming = listOf(incomingSpoofedFuture),
                deviceId = "dev-peer",
                sinceCursorMs = 0L,
                nowEpochMs = nowMs,
                maxClockSkewMs = 60_000L,
            )
        assertEquals(localHigher, conflict.merged.getValue("conflict-1"))
        assertEquals(1, conflict.stats.clamped)
        assertEquals(1, conflict.clampedCount)
        assertEquals(1, conflict.stats.keptLocal)
        assertEquals(0, conflict.stats.acceptedIncoming)
    }

    @Test
    fun mergeStampsOriginDeviceIdAndPreventsIdentitySpoofingWhenEnabled() {
        val spoofed =
            SyncEntityEnvelope(
                syncId = "s-1",
                entityType = "note",
                payloadJson = """{"v":"spoof"}""",
                updatedAtMs = 5_000L,
                originDeviceId = "zzz-spoofed",
            )
        val localHonest =
            SyncEntityEnvelope(
                syncId = "s-tie",
                entityType = "note",
                payloadJson = """{"v":"honest"}""",
                updatedAtMs = 5_000L,
                originDeviceId = "dev-m",
            )
        val spoofedTie =
            SyncEntityEnvelope(
                syncId = "s-tie",
                entityType = "note",
                payloadJson = """{"v":"spoof-tie"}""",
                updatedAtMs = 5_000L,
                originDeviceId = "zzz-spoofed",
            )

        val stamped =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("s-tie" to localHonest),
                incoming = listOf(spoofed, spoofedTie),
                deviceId = "dev-a",
                sinceCursorMs = 0L,
                stampOriginDeviceId = true,
            )

        assertEquals("dev-a", stamped.merged.getValue("s-1").originDeviceId)
        assertEquals(localHonest, stamped.merged.getValue("s-tie"))
        assertEquals(listOf(localHonest), stamped.outgoing)

        val blankDevice =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(spoofed),
                deviceId = "   ",
                sinceCursorMs = 0L,
                stampOriginDeviceId = true,
            )
        assertEquals("zzz-spoofed", blankDevice.merged.getValue("s-1").originDeviceId)
    }

    @Test
    fun mergeStampsOriginDeviceIdByDefaultAndKeepsItOnlyWhenExplicitlyDisabled() {
        val localHonest =
            SyncEntityEnvelope("s", "note", """{"v":"local"}""", 10L, originDeviceId = "dev-m")
        // Same timestamp and a forged origin that sorts above every real device.
        val forged =
            SyncEntityEnvelope("s", "note", """{"v":"forged"}""", 10L, originDeviceId = "zzz")
        val brandNew =
            SyncEntityEnvelope("n", "note", """{"v":"new"}""", 20L, originDeviceId = "spoofed")

        val defaults =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("s" to localHonest),
                incoming = listOf(forged, brandNew),
                deviceId = "dev-a",
                sinceCursorMs = 0L,
            )
        assertEquals(localHonest, defaults.merged.getValue("s"))
        assertEquals("dev-a", defaults.merged.getValue("n").originDeviceId)
        // Stamped records never echo back to the device that sent them.
        assertEquals(listOf(localHonest), defaults.outgoing)
        assertEquals("spoofed", brandNew.originDeviceId)

        val trustedRelay =
            BidirectionalLwwSyncEngine.merge(
                local = mapOf("s" to localHonest),
                incoming = listOf(forged, brandNew),
                deviceId = "dev-a",
                sinceCursorMs = 0L,
                stampOriginDeviceId = false,
            )
        assertEquals("""{"v":"forged"}""", trustedRelay.merged.getValue("s").payloadJson)
        assertEquals("spoofed", trustedRelay.merged.getValue("n").originDeviceId)
    }

    @Test
    fun mergeHandlesTimestampAdditionOverflowAndInvalidRecordsWithoutClamping() {
        val invalid =
            SyncEntityEnvelope(
                syncId = " ",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = Long.MAX_VALUE,
                originDeviceId = "dev-1",
            )
        val maxTs =
            SyncEntityEnvelope(
                syncId = "max-1",
                entityType = "note",
                payloadJson = "{}",
                updatedAtMs = Long.MAX_VALUE,
                originDeviceId = "dev-1",
            )

        val result =
            BidirectionalLwwSyncEngine.merge(
                local = emptyMap(),
                incoming = listOf(invalid, maxTs),
                deviceId = "dev-1",
                sinceCursorMs = 0L,
                nowEpochMs = Long.MAX_VALUE - 10L,
                maxClockSkewMs = BidirectionalLwwSyncEngine.DEFAULT_MAX_CLOCK_SKEW_MS,
            )

        assertEquals(1, result.stats.rejected)
        assertEquals(0, result.clampedCount)
        assertEquals(Long.MAX_VALUE, result.merged.getValue("max-1").updatedAtMs)
    }

    @Test
    fun mergeResultWireJsonMatchesGoSchemaWithoutTopLevelClampedCount() {
        val json =
            Json {
                encodeDefaults = true
                ignoreUnknownKeys = true
            }
        val wire =
            """{"merged":{},"outgoing":[],"next_cursor_ms":100,""" +
                """"stats":{"accepted_incoming":1,"deduped":0,"kept_local":0,"rejected":0,"clamped":2}}"""
        val decoded = json.decodeFromString(BidirectionalLwwMergeResult.serializer(), wire)

        assertEquals(2, decoded.stats.clamped)
        assertEquals(2, decoded.clampedCount)

        val encoded = json.encodeToString(BidirectionalLwwMergeResult.serializer(), decoded)
        assertTrue(encoded.contains("\"clamped\":2"))
        assertFalse(encoded.contains("clamped_count"))
    }
}

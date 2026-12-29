package dev.abeta.kmp.state.sync

import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.core.storage.KeyValueStore
import dev.abeta.kmp.core.time.MutableClock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FailingQuarantineKeyValueStore(
    private val delegate: InMemoryKeyValueStore = InMemoryKeyValueStore(),
) : KeyValueStore by delegate {
    var failQuarantineWrites: Boolean = false

    override fun putString(
        key: String,
        value: String,
    ) {
        if (failQuarantineWrites && key.contains(OfflineMutationQueue.QUARANTINE_KEY_SUFFIX)) {
            throw IllegalStateException("simulated quarantine storage full")
        }
        delegate.putString(key, value)
    }
}

class OfflineMutationQueueQuarantineTest {
    private val storageKey = OfflineMutationQueue.DEFAULT_STORAGE_KEY

    @Test
    fun corruptBlobIsQuarantinedAndSurfacedInsteadOfSilentlyDropped() =
        runTest {
            val kv = InMemoryKeyValueStore()
            kv.putString(storageKey, "{not-json")
            val queue =
                OfflineMutationQueue(
                    backingStore = kv,
                    clock = MutableClock(42L),
                    ioDispatcher = StandardTestDispatcher(testScheduler),
                )

            val quarantineKey = assertNotNull(queue.status.value.quarantinedStorageKey)
            assertEquals("$storageKey${OfflineMutationQueue.QUARANTINE_KEY_SUFFIX}42", quarantineKey)
            assertEquals("{not-json", kv.getString(quarantineKey))
            assertEquals(0, queue.status.value.pendingCount)

            // New writes still work and never overwrite the quarantined copy.
            queue.enqueue(type = "cart.add", payload = JsonPrimitive("sku-1"))
            assertEquals(1, queue.queue.value.size)
            assertEquals("{not-json", kv.getString(quarantineKey))
        }

    @Test
    fun validEntriesAreSalvagedWhenOnlySomeElementsAreCorrupt() =
        runTest {
            val kv = InMemoryKeyValueStore()
            val blob =
                """[{"id":"m1","type":"cart.add","payload":"sku-1","createdAtEpochMillis":1},{"id":7}]"""
            kv.putString(storageKey, blob)
            val queue = OfflineMutationQueue(backingStore = kv, clock = MutableClock(9L))

            assertEquals(listOf("m1"), queue.queue.value.map { it.id })
            val quarantineKey = assertNotNull(queue.status.value.quarantinedStorageKey)
            assertEquals(blob, kv.getString(quarantineKey))
        }

    @Test
    fun healthyBlobLoadsWithoutQuarantine() =
        runTest {
            val kv = InMemoryKeyValueStore()
            kv.putString(
                storageKey,
                """[{"id":"m1","type":"cart.add","payload":"sku-1","createdAtEpochMillis":1}]""",
            )
            val queue = OfflineMutationQueue(backingStore = kv)

            assertEquals(1, queue.status.value.pendingCount)
            assertNull(queue.status.value.quarantinedStorageKey)
            assertEquals(setOf(storageKey), kv.keys())
        }

    @Test
    fun repeatedRestartsDoNotDuplicateQuarantineEntries() =
        runTest {
            val kv = InMemoryKeyValueStore()
            val clock = MutableClock(10L)
            kv.putString(storageKey, "{not-json")

            val first = OfflineMutationQueue(backingStore = kv, clock = clock)
            val firstKey = assertNotNull(first.status.value.quarantinedStorageKey)
            assertNull(kv.getString(storageKey), "empty salvaged queue should clear corrupt primary key")

            clock.advanceByMillis(10L)
            val second = OfflineMutationQueue(backingStore = kv, clock = clock)
            assertNull(second.status.value.quarantinedStorageKey)
            assertEquals(setOf(firstKey), kv.keys())

            // Partially corrupt blob rewrites primary key with salvaged mutations only.
            val partial =
                """[{"id":"m1","type":"cart.add","payload":"sku-1","createdAtEpochMillis":1},{"id":7}]"""
            kv.putString(storageKey, partial)
            clock.advanceByMillis(10L)
            val third = OfflineMutationQueue(backingStore = kv, clock = clock)
            val thirdKey = assertNotNull(third.status.value.quarantinedStorageKey)
            assertEquals(listOf("m1"), third.queue.value.map { it.id })

            clock.advanceByMillis(10L)
            val fourth = OfflineMutationQueue(backingStore = kv, clock = clock)
            assertNull(fourth.status.value.quarantinedStorageKey)
            assertEquals(listOf("m1"), fourth.queue.value.map { it.id })
            val prefix = "$storageKey${OfflineMutationQueue.QUARANTINE_KEY_SUFFIX}"
            val corruptKeys = kv.keys().filter { it.startsWith(prefix) }
            assertEquals(setOf(firstKey, thirdKey), corruptKeys.toSet())
        }

    @Test
    fun quarantineRetainsAtMostThreeNewestCorruptBlobs() =
        runTest {
            val kv = InMemoryKeyValueStore()
            val prefix = "$storageKey${OfflineMutationQueue.QUARANTINE_KEY_SUFFIX}"
            listOf(100L, 200L, 300L, 400L, 500L).forEach { ts ->
                kv.putString(storageKey, "{corrupt-$ts")
                OfflineMutationQueue(backingStore = kv, clock = MutableClock(ts))
            }

            val retained = kv.keys().filter { it.startsWith(prefix) }.toSet()
            assertEquals(setOf("${prefix}300", "${prefix}400", "${prefix}500"), retained)
            assertFalse("${prefix}100" in kv.keys())
            assertFalse("${prefix}200" in kv.keys())
        }

    @Test
    fun failedQuarantinePreservesPrimaryBlobSurfacesCorruptionAndRetriesOnEnqueue() =
        runTest {
            val kv = FailingQuarantineKeyValueStore().apply { failQuarantineWrites = true }
            val clock = MutableClock(77L)
            kv.putString(storageKey, "{corrupt-do-not-drop")

            val queue =
                OfflineMutationQueue(
                    backingStore = kv,
                    clock = clock,
                    ioDispatcher = StandardTestDispatcher(testScheduler),
                )

            assertEquals(storageKey, queue.status.value.quarantinedStorageKey)
            assertEquals("{corrupt-do-not-drop", kv.getString(storageKey))

            // While quarantine write still fails, enqueue refuses to overwrite the un-quarantined blob.
            assertFailsWith<IllegalStateException> {
                queue.enqueue(type = "cart.add", payload = JsonPrimitive("sku-1"))
            }
            assertEquals("{corrupt-do-not-drop", kv.getString(storageKey))
            assertEquals(storageKey, queue.status.value.quarantinedStorageKey)

            // Once storage recovers, enqueue quarantines the raw blob before persisting the new mutation.
            kv.failQuarantineWrites = false
            clock.advanceByMillis(3L)
            queue.enqueue(type = "cart.add", payload = JsonPrimitive("sku-1"))

            val expectedQuarantineKey = "$storageKey${OfflineMutationQueue.QUARANTINE_KEY_SUFFIX}80"
            assertEquals(expectedQuarantineKey, queue.status.value.quarantinedStorageKey)
            assertEquals("{corrupt-do-not-drop", kv.getString(expectedQuarantineKey))
            assertEquals(1, queue.queue.value.size)
        }

    @Test
    fun clearRemovesPendingMutationsAndQuarantinedBlobs() =
        runTest {
            val kv = InMemoryKeyValueStore()
            kv.putString(storageKey, "{corrupt")
            val queue =
                OfflineMutationQueue(
                    backingStore = kv,
                    clock = MutableClock(55L),
                    ioDispatcher = StandardTestDispatcher(testScheduler),
                )
            val quarantineKey = assertNotNull(queue.status.value.quarantinedStorageKey)
            assertTrue(kv.contains(quarantineKey))

            queue.enqueue(type = "cart.add", payload = JsonPrimitive("sku-1"))
            queue.clear()

            assertNull(queue.status.value.quarantinedStorageKey)
            assertEquals(0, queue.status.value.pendingCount)
            assertFalse(kv.contains(storageKey))
            assertFalse(kv.contains(quarantineKey))
        }
}

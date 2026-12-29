package dev.abeta.kmp.state.sync

import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.core.time.MutableClock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
}

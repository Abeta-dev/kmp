package dev.abeta.kmp.state.session

import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.core.storage.KeyValueStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class CountingKeyValueStore(
    private val delegate: InMemoryKeyValueStore = InMemoryKeyValueStore(),
) : KeyValueStore by delegate {
    var writes: Int = 0
        private set
    var failWrites: Boolean = false

    override fun putString(
        key: String,
        value: String,
    ) {
        if (failWrites) {
            throw IllegalStateException("simulated disk write failure")
        }
        writes++
        delegate.putString(key, value)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PersistentSessionStoreTransientTest {
    @Test
    fun transientKeysStayInMemoryButNeverReachDisk() {
        val backing = CountingKeyValueStore()
        val store = PersistentSessionStore(backingStore = backing)
        store.markTransient(listOf("password"))
        val writesBefore = backing.writes

        store.put("password", JsonPrimitive("hunter2"))
        store.put("email", JsonPrimitive("a@example.com"))

        assertEquals("hunter2", (store.get("password") as JsonPrimitive).content)
        val raw = backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty()
        assertFalse(raw.contains("hunter2"), "transient value must never be persisted")
        assertTrue(raw.contains("a@example.com"))
        // Only the non-transient put triggers a write.
        assertEquals(writesBefore + 1, backing.writes)

        val reloaded = PersistentSessionStore(backingStore = backing)
        assertNull(reloaded.get("password"))
        assertEquals("a@example.com", (reloaded.get("email") as JsonPrimitive).content)
    }

    @Test
    fun markTransientScrubsValuesWrittenByEarlierBuilds() {
        val backing = InMemoryKeyValueStore()
        PersistentSessionStore(backingStore = backing).apply {
            put("otp", JsonPrimitive("123456"))
            put("city", JsonPrimitive("Pune"))
        }
        assertTrue(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty().contains("123456"))

        val upgraded = PersistentSessionStore(backingStore = backing)
        upgraded.markTransient(setOf("otp"))

        assertNull(upgraded.get("otp"), "legacy disk-hydrated transient key must be evicted from memory")
        assertEquals("Pune", (upgraded.get("city") as JsonPrimitive).content)
        val raw = backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty()
        assertFalse(raw.contains("123456"))
        assertTrue(raw.contains("Pune"))
    }

    @Test
    fun markTransientKeepsInProcessWrittenValueWhileEvictingDiskHydratedSecret() {
        val backing = InMemoryKeyValueStore()
        PersistentSessionStore(backingStore = backing).apply {
            put("password", JsonPrimitive("legacy-disk-pass"))
            put("otp", JsonPrimitive("legacy-disk-otp"))
            put("city", JsonPrimitive("Pune"))
        }

        val upgraded = PersistentSessionStore(backingStore = backing)
        upgraded.put("otp", JsonPrimitive("fresh-in-process-otp"))
        upgraded.markTransient(setOf("password", "otp"))

        assertNull(upgraded.get("password"))
        assertEquals("fresh-in-process-otp", (upgraded.get("otp") as JsonPrimitive).content)
        val raw = backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty()
        assertFalse(raw.contains("legacy-disk-pass"))
        assertFalse(raw.contains("fresh-in-process-otp"))
        assertTrue(raw.contains("Pune"))
    }

    @Test
    fun emptyStoreWithTransientKeysDoesNotWriteEmptyObjectOnInit() {
        val backing = CountingKeyValueStore()
        PersistentSessionStore(backingStore = backing, transientKeys = setOf("password", "otp"))

        assertEquals(0, backing.writes)
        assertNull(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY))
    }

    @Test
    fun constructorTransientKeysAreDroppedOnLoad() {
        val backing = InMemoryKeyValueStore()
        PersistentSessionStore(backingStore = backing).put("pin", JsonPrimitive("0000"))

        val store = PersistentSessionStore(backingStore = backing, transientKeys = setOf("pin"))

        assertNull(store.get("pin"))
        assertFalse(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty().contains("0000"))
    }

    @Test
    fun writeScopeCoalescesRapidMutationsIntoOneDebouncedWrite() =
        runTest {
            val backing = CountingKeyValueStore()
            val writeScope = TestScope(StandardTestDispatcher(testScheduler))
            val store =
                PersistentSessionStore(
                    backingStore = backing,
                    writeScope = writeScope,
                    writeDebounceMillis = 200L,
                )

            "hello".forEachIndexed { index, _ ->
                store.put("name", JsonPrimitive("hello".take(index + 1)))
            }
            assertEquals("hello", (store.get("name") as JsonPrimitive).content)
            assertEquals(0, backing.writes, "no synchronous write on the caller thread")

            writeScope.advanceTimeBy(199L)
            writeScope.runCurrent()
            assertEquals(0, backing.writes)

            writeScope.advanceTimeBy(2L)
            writeScope.runCurrent()
            assertEquals(1, backing.writes)
            assertTrue(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty().contains("hello"))
        }

    @Test
    fun flushWritesPendingSnapshotImmediately() =
        runTest {
            val backing = CountingKeyValueStore()
            val writeScope = TestScope(StandardTestDispatcher(testScheduler))
            val store = PersistentSessionStore(backingStore = backing, writeScope = writeScope)

            store.put("step", JsonPrimitive(2))
            assertEquals(0, backing.writes)
            store.flush()
            assertEquals(1, backing.writes)

            // The debounced job sees the write already happened and does not write again.
            writeScope.advanceTimeBy(PersistentSessionStore.DEFAULT_WRITE_DEBOUNCE_MILLIS + 1L)
            writeScope.runCurrent()
            assertEquals(1, backing.writes)
        }

    @Test
    fun clearCancelsPendingDebounceAndCleanFlushDoesNotWriteEmptyObject() =
        runTest {
            val backing = CountingKeyValueStore()
            val writeScope = TestScope(StandardTestDispatcher(testScheduler))
            val store = PersistentSessionStore(backingStore = backing, writeScope = writeScope)

            // Flushing a clean store performs zero disk I/O.
            store.flush()
            assertEquals(0, backing.writes)
            assertNull(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY))

            store.put("step", JsonPrimitive(1))
            store.clear()

            writeScope.advanceTimeBy(PersistentSessionStore.DEFAULT_WRITE_DEBOUNCE_MILLIS + 10L)
            writeScope.runCurrent()
            assertEquals(0, backing.writes)
            assertNull(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY))

            // Flushing after clear must not resurrect "{}" on disk.
            store.flush()
            assertEquals(0, backing.writes)
            assertNull(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY))
        }

    @Test
    fun debouncedWriteFailureDoesNotCrashScopeAndRetriesOnFlush() =
        runTest {
            val backing = CountingKeyValueStore().apply { failWrites = true }
            val parentJob = Job()
            val writeScope = TestScope(StandardTestDispatcher(testScheduler) + parentJob)
            val store =
                PersistentSessionStore(
                    backingStore = backing,
                    writeScope = writeScope,
                    writeDebounceMillis = 100L,
                )

            store.put("draft", JsonPrimitive("hello"))
            writeScope.advanceTimeBy(150L)
            writeScope.runCurrent()

            assertTrue(parentJob.isActive, "I/O error inside debounced write must not crash writeScope")
            assertEquals(0, backing.writes)
            assertNull(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY))

            backing.failWrites = false
            store.flush()
            assertEquals(1, backing.writes)
            assertTrue(backing.getString(PersistentSessionStore.DEFAULT_STORAGE_KEY).orEmpty().contains("hello"))
            parentJob.cancel()
        }
}

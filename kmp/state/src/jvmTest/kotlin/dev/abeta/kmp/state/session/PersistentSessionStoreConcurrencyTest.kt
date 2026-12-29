package dev.abeta.kmp.state.session

import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.core.storage.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class RecordingKeyValueStore(
    private val delegate: InMemoryKeyValueStore = InMemoryKeyValueStore(),
) : KeyValueStore by delegate {
    val persistedPayloads = CopyOnWriteArrayList<String>()

    override fun putString(
        key: String,
        value: String,
    ) {
        persistedPayloads.add(value)
        delegate.putString(key, value)
    }
}

class PersistentSessionStoreConcurrencyTest {
    @Test
    fun concurrentPersistAndMarkTransientPutNeverWritesTransientSecretToDisk() =
        runBlocking {
            val backing = RecordingKeyValueStore()
            val store = PersistentSessionStore(backingStore = backing)
            val iterations = 250

            val writer =
                async(Dispatchers.Default) {
                    repeat(iterations) { index ->
                        val secretKey = "password_$index"
                        store.markTransient(listOf(secretKey))
                        store.put(secretKey, JsonPrimitive("hunter2_$index"))
                        store.put("public_$index", JsonPrimitive("ok_$index"))
                    }
                }
            val flusher =
                async(Dispatchers.Default) {
                    repeat(iterations) { index ->
                        store.put("tick", JsonPrimitive(index))
                        store.flush()
                    }
                }

            writer.await()
            flusher.await()
            store.flush()

            assertTrue(backing.persistedPayloads.isNotEmpty())
            val leaked = backing.persistedPayloads.firstOrNull { it.contains("hunter2_") }
            assertFalse(leaked != null, "Transient secret leaked to disk payload: $leaked")
        }
}

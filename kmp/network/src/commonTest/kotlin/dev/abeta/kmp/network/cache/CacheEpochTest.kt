package dev.abeta.kmp.network.cache

import dev.abeta.kmp.core.error.UnauthorizedError
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.network.client.ConditionalHttpResult
import dev.abeta.kmp.network.client.HttpClientFactory
import dev.abeta.kmp.network.client.KtorHttpTransport
import dev.abeta.kmp.network.client.safeGet
import dev.abeta.kmp.network.client.safeGetConditional
import dev.abeta.kmp.network.config.NetworkConfig
import dev.abeta.kmp.network.config.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CacheEpochTest {
    @Serializable
    private data class ItemDto(
        val id: String,
    )

    @Test
    fun formatAndParseRoundTripCanonicalAndGlobalOnlyHeaders() {
        assertEquals("X-Cache-Epoch", CacheEpochHeader.DEFAULT_CACHE_EPOCH_HEADER)

        val canonicalCases =
            listOf(
                CacheEpochs(0L, 0L) to "g:0:u:0",
                CacheEpochs(12L, 5L) to "g:12:u:5",
                CacheEpochs(42L, 0L) to "g:42:u:0",
                CacheEpochs(0L, 99L) to "g:0:u:99",
                CacheEpochs(Long.MAX_VALUE, Long.MAX_VALUE) to
                    "g:9223372036854775807:u:9223372036854775807",
            )
        for ((epochs, expectedHeader) in canonicalCases) {
            assertEquals(expectedHeader, epochs.formatHeader())
            assertEquals(expectedHeader, CacheEpochHeader.format(epochs))
            assertEquals(epochs, CacheEpochHeader.parse(expectedHeader))
        }

        val globalOnlyCases =
            listOf(
                0L to "g:0",
                12L to "g:12",
                Long.MAX_VALUE to "g:9223372036854775807",
            )
        for ((globalEpoch, expectedHeader) in globalOnlyCases) {
            assertEquals(expectedHeader, CacheEpochHeader.formatGlobal(globalEpoch))
            assertEquals(expectedHeader, CacheEpochs(globalEpoch, 0L).formatGlobalHeader())
            assertEquals(CacheEpochs(globalEpoch, 0L), CacheEpochHeader.parse(expectedHeader))
        }
    }

    @Test
    fun parseRejectsMalformedNegativeWhitespaceControlAndOverflowInputs() {
        val invalidHeaders =
            listOf(
                null,
                "",
                "g:",
                "g:01",
                "g:-1",
                "g:1a",
                "g:1 ",
                "g:1:x:2",
                "g:9223372036854775808",
                "1:u:2",
                "G:1:u:2",
                "g:1:U:2",
                " g:1:u:2",
                "g:1:u:2 ",
                "g: 1:u:2",
                "g:1:u: 2",
                "g:1:u:2\r\nX-Injected: 1",
                "g:1:u:2\n",
                "g::u:0",
                "g:0:u:",
                "g:-1:u:0",
                "g:0:u:-1",
                "g:+1:u:0",
                "g:0:u:+1",
                "g:01:u:0",
                "g:0:u:00",
                "g:1a:u:0",
                "g:1:u:2b",
                "g:1_000:u:0",
                "g:1:u:2:u:3",
                "g:9223372036854775808:u:0",
                "g:0:u:9223372036854775808",
                "g:18446744073709551615:u:0",
                "g:" + "9".repeat(50) + ":u:0",
            )

        for (raw in invalidHeaders) {
            assertNull(CacheEpochHeader.parse(raw), "Expected null for invalid header: $raw")
        }
    }

    @Test
    fun cacheEpochsRejectsNegativeConstructorValues() {
        assertFailsWith<IllegalArgumentException> { CacheEpochs(globalEpoch = -1L, userEpoch = 0L) }
        assertFailsWith<IllegalArgumentException> { CacheEpochs(globalEpoch = 0L, userEpoch = -1L) }
        assertFailsWith<IllegalArgumentException> { CacheEpochHeader.formatGlobal(-1L) }
    }

    @Test
    fun trackerEnforcesMonotonicHighWaterMarksAcrossOutOfOrderResponses() {
        val tracker = CacheEpochTracker()
        assertEquals(CacheEpochs.ZERO, tracker.current)

        val initialZero = tracker.observeHeader("g:0:u:0")
        assertFalse(initialZero.invalidateGlobal)
        assertFalse(initialZero.invalidateUser)
        assertFalse(initialZero.shouldInvalidate)
        assertEquals(CacheEpochs(0L, 0L), initialZero.current)

        val globalBump = tracker.observeHeader("g:5:u:0")
        assertTrue(globalBump.invalidateGlobal)
        assertFalse(globalBump.invalidateUser)
        assertTrue(globalBump.shouldInvalidate)
        assertEquals(CacheEpochs(5L, 0L), globalBump.current)

        val userBump = tracker.observeHeader("g:5:u:3")
        assertFalse(userBump.invalidateGlobal)
        assertTrue(userBump.invalidateUser)
        assertEquals(CacheEpochs(5L, 3L), userBump.current)

        // Lagging out-of-order response must never roll back or trigger invalidation.
        val lagging = tracker.observeHeader("g:2:u:1")
        assertFalse(lagging.invalidateGlobal)
        assertFalse(lagging.invalidateUser)
        assertFalse(lagging.shouldInvalidate)
        assertEquals(CacheEpochs(5L, 3L), lagging.current)
        assertEquals(CacheEpochs(5L, 3L), tracker.current)

        // Mixed out-of-order response with lower global but higher user advances only userEpoch.
        val mixed = tracker.observeHeader("g:4:u:7")
        assertFalse(mixed.invalidateGlobal)
        assertTrue(mixed.invalidateUser)
        assertEquals(CacheEpochs(5L, 7L), mixed.current)

        // Simultaneous jump in both global and user triggers both flags.
        val both = tracker.observeHeader("g:9:u:10")
        assertTrue(both.invalidateGlobal)
        assertTrue(both.invalidateUser)
        assertEquals(CacheEpochs(9L, 10L), both.current)
        assertEquals(CacheEpochs(9L, 10L), tracker.epochs.value)
    }

    @Test
    fun trackerFailsOpenOnMalformedOrMissingHeadersAndSupportsCaseInsensitiveHeaderLookup() {
        val tracker = CacheEpochTracker(initial = CacheEpochs(globalEpoch = 3L, userEpoch = 2L))

        val missing = tracker.observeHeaders(mapOf("Content-Type" to "application/json"))
        assertFalse(missing.shouldInvalidate)
        assertEquals(CacheEpochs(3L, 2L), missing.current)

        val malformed = tracker.observeHeaders(mapOf("x-cache-epoch" to "g:99:u:bad"))
        assertFalse(malformed.shouldInvalidate)
        assertEquals(CacheEpochs(3L, 2L), malformed.current)

        val valid = tracker.observeHeaders(mapOf("x-cache-epoch" to "g:4:u:2"))
        assertTrue(valid.invalidateGlobal)
        assertFalse(valid.invalidateUser)
        assertEquals(CacheEpochs(4L, 2L), valid.current)

        assertEquals(
            CacheEpochs(8L, 1L),
            CacheEpochHeader.parseFromHeaders(mapOf("X-CACHE-EPOCH" to "g:8:u:1")),
        )
    }

    @Test
    fun trackerResetAndResetUserEpochBehaveDeterministically() {
        val tracker = CacheEpochTracker(CacheEpochs(globalEpoch = 6L, userEpoch = 4L))

        tracker.resetUserEpoch()
        assertEquals(CacheEpochs(globalEpoch = 6L, userEpoch = 0L), tracker.current)

        // Calling resetUserEpoch again when already zero is a safe no-op.
        tracker.resetUserEpoch()
        assertEquals(CacheEpochs(globalEpoch = 6L, userEpoch = 0L), tracker.current)

        val postSignIn = tracker.observe(CacheEpochs(globalEpoch = 6L, userEpoch = 1L))
        assertFalse(postSignIn.invalidateGlobal)
        assertTrue(postSignIn.invalidateUser)

        tracker.reset()
        assertEquals(CacheEpochs.ZERO, tracker.current)
    }

    @Test
    fun pureObserveHelperIsStatelessAndDeterministic() {
        val decision =
            CacheEpochTracker.observe(
                previous = CacheEpochs(globalEpoch = 10L, userEpoch = 2L),
                observed = CacheEpochs(globalEpoch = 8L, userEpoch = 5L),
            )
        assertFalse(decision.invalidateGlobal)
        assertTrue(decision.invalidateUser)
        assertEquals(CacheEpochs(globalEpoch = 10L, userEpoch = 5L), decision.current)
    }

    @Test
    fun trackerLinearizesConcurrentObservationsWithoutLostUpdates() =
        runTest {
            val tracker = CacheEpochTracker()
            val results =
                (1..64)
                    .map { step ->
                        async(Dispatchers.Default) {
                            tracker.observe(
                                CacheEpochs(
                                    globalEpoch = step.toLong(),
                                    userEpoch = (65 - step).toLong(),
                                ),
                            )
                        }
                    }.awaitAll()

            assertEquals(CacheEpochs(globalEpoch = 64L, userEpoch = 64L), tracker.current)
            assertTrue(results.any { it.invalidateGlobal })
            assertTrue(results.any { it.invalidateUser })
        }

    @Test
    fun cacheEpochsSerializesWithSnakeCaseWireKeys() {
        val json = Json { encodeDefaults = true }
        val epochs = CacheEpochs(globalEpoch = 14L, userEpoch = 3L)
        val encoded = json.encodeToString(CacheEpochs.serializer(), epochs)

        assertTrue(encoded.contains("\"global_epoch\":14"))
        assertTrue(encoded.contains("\"user_epoch\":3"))
        assertEquals(epochs, json.decodeFromString(CacheEpochs.serializer(), encoded))
    }

    @Test
    fun observeHeaderValuesHandlesDuplicateCommaFoldedAndStrictSingleValues() {
        assertFailsWith<IllegalArgumentException> { CacheEpochTracker(headerName = "   ") }

        val tracker = CacheEpochTracker()
        assertFalse(tracker.observeHeaderValues(emptyList()).shouldInvalidate)
        // Single-value leading whitespace remains rejected strictly.
        assertFalse(tracker.observeHeaderValues(listOf(" g:9:u:9")).shouldInvalidate)
        assertEquals(CacheEpochs.ZERO, tracker.current)

        // Duplicate headers atomically advance to element-wise maxima across all valid values.
        val dup = tracker.observeHeaderValues(listOf("invalid", "g:4:u:2", "g:2:u:7"))
        assertTrue(dup.invalidateGlobal)
        assertTrue(dup.invalidateUser)
        assertEquals(CacheEpochs(globalEpoch = 4L, userEpoch = 7L), dup.current)
        assertEquals(CacheEpochs(globalEpoch = 4L, userEpoch = 7L), tracker.current)

        // RFC 9110 comma-folded header advances while rejecting CR/LF-injected segments.
        val folded = tracker.observeHeaderValues(listOf("g:6:u:5, g:9:u:9\r\nX-Evil: 1"))
        assertTrue(folded.invalidateGlobal)
        assertFalse(folded.invalidateUser)
        assertEquals(CacheEpochs(globalEpoch = 6L, userEpoch = 7L), folded.current)
    }

    private fun buildCacheEpochMockEngine(): MockEngine =
        MockEngine { request ->
            when (request.url.encodedPath) {
                "/v1/ok" -> {
                    respond(
                        content = """{"id":"ok"}""",
                        status = HttpStatusCode.OK,
                        headers =
                            headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                CacheEpochHeader.DEFAULT_CACHE_EPOCH_HEADER to listOf("g:3:u:1"),
                            ),
                    )
                }

                "/v1/not-modified" -> {
                    respond(
                        content = "",
                        status = HttpStatusCode.NotModified,
                        headers =
                            headersOf(
                                HttpHeaders.ETag to listOf("\"v2\""),
                                "x-cache-epoch" to listOf("g:3:u:4"),
                            ),
                    )
                }

                "/v1/unauthorized" -> {
                    respond(
                        content = "Expired",
                        status = HttpStatusCode.Unauthorized,
                        headers =
                            headersOf(
                                CacheEpochHeader.DEFAULT_CACHE_EPOCH_HEADER to listOf("g:7:u:4"),
                            ),
                    )
                }

                else -> {
                    respond(
                        content = """{"id":"dup"}""",
                        status = HttpStatusCode.OK,
                        headers =
                            headersOf(
                                HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                                CacheEpochHeader.DEFAULT_CACHE_EPOCH_HEADER to listOf("g:8:u:2", "g:6:u:9"),
                            ),
                    )
                }
            }
        }

    @Test
    fun ktorHttpTransportObservesCacheEpochOn200And304And401AndDuplicateHeaders() =
        runTest {
            val tracker = CacheEpochTracker()
            val config =
                NetworkConfig(
                    baseUrl = "https://api.abeta.dev",
                    retry = RetryPolicy(maxRetries = 0),
                )
            val transport =
                KtorHttpTransport(
                    httpClient = HttpClientFactory.create(config = config, engine = buildCacheEpochMockEngine()),
                    cacheEpochTracker = tracker,
                )

            assertIs<AppResult.Success<ItemDto>>(transport.safeGet<ItemDto>("/v1/ok"))
            assertEquals(CacheEpochs(globalEpoch = 3L, userEpoch = 1L), tracker.current)

            val cond =
                assertIs<AppResult.Success<ConditionalHttpResult<ItemDto>>>(
                    transport.safeGetConditional<ItemDto>("/v1/not-modified", ifNoneMatch = "\"v2\""),
                )
            assertIs<ConditionalHttpResult.NotModified>(cond.value)
            assertEquals(CacheEpochs(globalEpoch = 3L, userEpoch = 4L), tracker.current)

            val unauth = assertIs<AppResult.Failure>(transport.safeGet<ItemDto>("/v1/unauthorized"))
            assertIs<UnauthorizedError>(unauth.error)
            assertEquals(CacheEpochs(globalEpoch = 7L, userEpoch = 4L), tracker.current)

            assertIs<AppResult.Success<ItemDto>>(transport.safeGet<ItemDto>("/v1/duplicate"))
            assertEquals(CacheEpochs(globalEpoch = 8L, userEpoch = 9L), tracker.current)
        }
}

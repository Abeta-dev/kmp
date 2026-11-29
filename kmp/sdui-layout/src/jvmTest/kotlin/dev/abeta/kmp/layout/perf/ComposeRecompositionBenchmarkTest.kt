package dev.abeta.kmp.layout.perf

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.atoms.atoms.generateQrMatrix
import dev.abeta.kmp.atoms.modifiers.LocalUiHapticFeedback
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.ButtonAtom
import dev.abeta.kmp.contracts.FloatingCartSpec
import dev.abeta.kmp.contracts.FormSnippetData
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.ProductCardSnippetData
import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.contracts.SnippetTypes
import dev.abeta.kmp.contracts.StepperAtom
import dev.abeta.kmp.contracts.TextAtom
import dev.abeta.kmp.contracts.TextFieldAtom
import dev.abeta.kmp.core.error.ValidationError
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.core.time.MutableClock
import dev.abeta.kmp.layout.engine.LayoutUiState
import dev.abeta.kmp.layout.engine.extractProductCards
import dev.abeta.kmp.layout.media.ImageBytesFetcher
import dev.abeta.kmp.layout.media.KtorImageBytesFetcher
import dev.abeta.kmp.layout.media.KtorImageRenderer
import dev.abeta.kmp.layout.repository.CachedScreenRepository
import dev.abeta.kmp.layout.repository.ScreenCachePolicy
import dev.abeta.kmp.layout.repository.ScreenRepository
import dev.abeta.kmp.layout.snippet.BuiltInSnippetModule
import dev.abeta.kmp.layout.snippet.SnippetRegistry
import dev.abeta.kmp.layout.snippet.SnippetRenderer
import dev.abeta.kmp.layout.ui.SduiScreen
import dev.abeta.kmp.tokens.DesignTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

@OptIn(ExperimentalTestApi::class)
class ComposeRecompositionBenchmarkTest {
    @Test
    fun formInputAndToastUpdatesDoNotTriggerRecompositionStormAcrossUnrelatedSnippets() =
        runComposeUiTest {
            val probeRecompositions = mutableMapOf<String, Int>()
            val registry =
                BuiltInSnippetModule
                    .registerDefaults(SnippetRegistry.builder())
                    .register(createRecompositionProbeRenderer(probeRecompositions))
                    .build()
            val page = buildRecompositionIsolationPage()

            var updateToast: ((ActionOutcome.ToastRequested?) -> Unit)? = null
            setContent {
                RecompositionBenchHost(
                    page = page,
                    registry = registry,
                    onBindToastUpdater = { updateToast = it },
                )
            }

            waitForIdle()
            onNodeWithTag("probe_static_probe_1").assertIsDisplayed()
            val baselineCount = probeRecompositions["static_probe_1"] ?: 0
            assertTrue(baselineCount >= 1, "Expected initial composition of static probe snippet")

            onNode(hasSetTextAction()).performTextInput("Ring doorbell twice")
            waitForIdle()
            onNodeWithText("Ring doorbell twice").assertIsDisplayed()
            assertEquals(
                baselineCount,
                probeRecompositions["static_probe_1"],
                "Typing into an unrelated form snippet must not recompose static sibling snippets",
            )

            runOnIdle {
                updateToast?.invoke(ActionOutcome.ToastRequested(message = "Saved note", variant = "success"))
            }
            waitForIdle()
            onNodeWithText("Saved note").assertIsDisplayed()
            assertEquals(
                baselineCount,
                probeRecompositions["static_probe_1"],
                "Showing a toast must not recompose unrelated sibling snippets",
            )

            runOnIdle { updateToast?.invoke(null) }
            waitForIdle()
            assertEquals(
                baselineCount,
                probeRecompositions["static_probe_1"],
                "Dismissing a toast must not recompose unrelated sibling snippets",
            )
        }

    @Test
    fun ktorImageRendererEnforcesByteBudgetLruAndFlickerFreePeek() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var fetchCount = 0
            val renderer =
                KtorImageRenderer(
                    fetcher =
                        ImageBytesFetcher {
                            fetchCount += 1
                            AppResult.Success(PNG_1X1_RGBA_BYTES)
                        },
                    maxCacheEntries = 10,
                    maxCacheBytes = 8L,
                    decodeDispatcher = dispatcher,
                )

            assertNull(renderer.peekCachedBitmap("https://cdn.abeta.dev/img-1.png"))
            assertIs<AppResult.Success<*>>(renderer.loadBitmap("https://cdn.abeta.dev/img-1.png"))
            assertNotNull(renderer.peekCachedBitmap("https://cdn.abeta.dev/img-1.png"))
            assertEquals(1, renderer.cacheSize())
            assertEquals(4L, renderer.cacheBytes())

            assertIs<AppResult.Success<*>>(renderer.loadBitmap("https://cdn.abeta.dev/img-2.png"))
            assertEquals(2, renderer.cacheSize())
            assertEquals(8L, renderer.cacheBytes())

            // Promote img-1 so img-2 becomes LRU; loading img-3 (4 bytes) exceeds 8-byte budget and evicts img-2.
            assertIs<AppResult.Success<*>>(renderer.loadBitmap("https://cdn.abeta.dev/img-1.png"))
            assertEquals(2, fetchCount)
            assertIs<AppResult.Success<*>>(renderer.loadBitmap("https://cdn.abeta.dev/img-3.png"))
            assertEquals(3, fetchCount)
            assertEquals(2, renderer.cacheSize())
            assertEquals(8L, renderer.cacheBytes())
            assertNotNull(renderer.peekCachedBitmap("https://cdn.abeta.dev/img-1.png"))
            assertNull(renderer.peekCachedBitmap("https://cdn.abeta.dev/img-2.png"))
            assertNotNull(renderer.peekCachedBitmap("https://cdn.abeta.dev/img-3.png"))

            renderer.clearCacheSync()
            assertNull(renderer.peekCachedBitmap("https://cdn.abeta.dev/img-1.png"))
            assertEquals(0, renderer.cacheSize())
            assertEquals(0L, renderer.cacheBytes())

            verifyOversizedImageHandling(dispatcher)
        }

    @Test
    fun hotPathMicroBenchmarksStayWithinRegressionThresholds() =
        runTest {
            val rawStoreHomeJson = loadStoreHomeJsonOrSynthesize()
            val clock = TimeSource.Monotonic

            val warmedPage = SduiJson.decodeFromString(PageResponse.serializer(), rawStoreHomeJson)
            extractProductCards(warmedPage)
            generateQrMatrix("abeta://pay/upi?pa=merchant@abeta&am=42.50&tr=WARMUP")

            val (decodedPage, decodeMs) = measureJsonDecode(clock, rawStoreHomeJson, DECODE_ITERATIONS)
            val (extractedCount, cartMs) = measureCartExtraction(clock, decodedPage, CART_ITERATIONS)
            assertTrue(extractedCount > 0, "Expected at least one ProductCard in store-home benchmark payload")

            val (qrSize, qrMs) = measureQrGeneration(clock, QR_ITERATIONS)
            assertTrue(qrSize >= 21)

            val cacheMs = measureBoundedCacheEviction(clock, StandardTestDispatcher(testScheduler))

            println(
                "[PERF BENCHMARK] " +
                    "SduiJson.decode($DECODE_ITERATIONS ops): ${decodeMs}ms " +
                    "(${decodeMs.toDouble() / DECODE_ITERATIONS} ms/op) | " +
                    "extractProductCards($CART_ITERATIONS ops): ${cartMs}ms " +
                    "(${cartMs.toDouble() / CART_ITERATIONS} ms/op) | " +
                    "generateQrMatrix($QR_ITERATIONS ops): ${qrMs}ms " +
                    "(${qrMs.toDouble() / QR_ITERATIONS} ms/op) | " +
                    "CachedScreenRepository LRU($CACHE_WRITES writes, cap=$CACHE_CAP): ${cacheMs}ms",
            )

            assertTrue(decodeMs < BENCHMARK_CEILING_MS, "SduiJson decode regression: ${decodeMs}ms")
            assertTrue(cartMs < BENCHMARK_CEILING_MS, "extractProductCards regression: ${cartMs}ms")
            assertTrue(qrMs < BENCHMARK_CEILING_MS, "generateQrMatrix regression: ${qrMs}ms")
            assertTrue(cacheMs < BENCHMARK_CEILING_MS, "CachedScreenRepository LRU regression: ${cacheMs}ms")
        }

    @Composable
    @Suppress("ktlint:standard:function-naming", "FunctionName")
    private fun RecompositionBenchHost(
        page: PageResponse,
        registry: SnippetRegistry,
        onBindToastUpdater: ((ActionOutcome.ToastRequested?) -> Unit) -> Unit,
    ) {
        var readyState by remember { mutableStateOf(LayoutUiState.Ready(page = page)) }
        onBindToastUpdater { nextToast ->
            readyState =
                readyState.copy(
                    activeToast = nextToast,
                    toastSequence = readyState.toastSequence + 1L,
                )
        }
        val handleAction = remember { { _: ActionRef -> } }
        val handleFormChange =
            remember {
                { fieldId: String, value: String ->
                    readyState = readyState.copy(formValues = readyState.formValues + (fieldId to value))
                }
            }
        val handleDismissToast = remember { { readyState = readyState.copy(activeToast = null) } }
        DesignTheme(darkTheme = false, reducedMotion = true) {
            SduiScreen(
                state = readyState,
                snippetRegistry = registry,
                onAction = handleAction,
                onFormValueChange = handleFormChange,
                onDismissToast = handleDismissToast,
            )
        }
    }

    private fun createRecompositionProbeRenderer(counts: MutableMap<String, Int>): SnippetRenderer<JsonObject> =
        object : SnippetRenderer<JsonObject> {
            override val snippetType: String = PROBE_SNIPPET_TYPE

            override fun decode(data: JsonObject): AppResult<JsonObject> = AppResult.Success(data)

            @Composable
            @Suppress("ktlint:standard:function-naming", "FunctionName")
            override fun Render(
                model: JsonObject,
                envelope: SnippetEnvelope,
                formValues: Map<String, String>,
                onFormValueChange: (String, String) -> Unit,
                onAction: (ActionRef) -> Unit,
            ) {
                val haptic = LocalUiHapticFeedback.current
                SideEffect {
                    checkNotNull(haptic)
                    counts[envelope.snippetId] = (counts[envelope.snippetId] ?: 0) + 1
                }
                Text(
                    text = "Static Probe ${envelope.snippetId}",
                    modifier = Modifier.testTag("probe_${envelope.snippetId}"),
                )
            }
        }

    private fun buildRecompositionIsolationPage(): PageResponse {
        val formData =
            SduiJson.encodeToJsonElement(
                FormSnippetData.serializer(),
                FormSnippetData(
                    formId = "bench_form",
                    fields =
                        listOf(
                            TextFieldAtom(
                                fieldId = "delivery_note",
                                label = "Delivery Note",
                                placeholder = "Leave at door",
                            ),
                        ),
                ),
            ) as JsonObject
        return PageResponse(
            pageId = "recomp_isolation_bench",
            snippets =
                listOf(
                    SnippetEnvelope(
                        snippetId = "static_probe_1",
                        snippetType = PROBE_SNIPPET_TYPE,
                        data = buildJsonObject { put("label", "constant") },
                    ),
                    SnippetEnvelope(
                        snippetId = "note_form",
                        snippetType = SnippetTypes.FORM,
                        data = formData,
                    ),
                ),
        )
    }

    private suspend fun verifyOversizedImageHandling(dispatcher: CoroutineDispatcher) {
        val tinyBudgetRenderer =
            KtorImageRenderer(
                fetcher = ImageBytesFetcher { AppResult.Success(PNG_1X1_RGBA_BYTES) },
                maxCacheEntries = 4,
                maxCacheBytes = 2L,
                decodeDispatcher = dispatcher,
            )
        assertIs<AppResult.Success<*>>(tinyBudgetRenderer.loadBitmap("https://cdn.abeta.dev/oversized.png"))
        assertEquals(0, tinyBudgetRenderer.cacheSize())
        assertNull(tinyBudgetRenderer.peekCachedBitmap("https://cdn.abeta.dev/oversized.png"))

        val oversizedClient =
            HttpClient(
                MockEngine {
                    respond(
                        content = byteArrayOf(0),
                        status = HttpStatusCode.OK,
                        headers =
                            headersOf(
                                HttpHeaders.ContentLength,
                                (KtorImageBytesFetcher.MAX_IMAGE_BYTES + 1).toString(),
                            ),
                    )
                },
            )
        try {
            val oversizedResult = KtorImageBytesFetcher(oversizedClient).fetch("https://cdn.abeta.dev/huge.png")
            assertIs<ValidationError>(assertIs<AppResult.Failure>(oversizedResult).error)
        } finally {
            oversizedClient.close()
        }
    }

    private fun measureJsonDecode(
        clock: TimeSource.Monotonic,
        rawJson: String,
        iterations: Int,
    ): Pair<PageResponse, Long> {
        val start = clock.markNow()
        var decoded = SduiJson.decodeFromString(PageResponse.serializer(), rawJson)
        repeat(iterations - 1) {
            decoded = SduiJson.decodeFromString(PageResponse.serializer(), rawJson)
        }
        return decoded to start.elapsedNow().inWholeMilliseconds
    }

    private fun measureCartExtraction(
        clock: TimeSource.Monotonic,
        page: PageResponse,
        iterations: Int,
    ): Pair<Int, Long> {
        val start = clock.markNow()
        var count = 0
        repeat(iterations) {
            count = extractProductCards(page).size
        }
        return count to start.elapsedNow().inWholeMilliseconds
    }

    private fun measureQrGeneration(
        clock: TimeSource.Monotonic,
        iterations: Int,
    ): Pair<Int, Long> {
        val start = clock.markNow()
        var qrSize = 0
        repeat(iterations) { idx ->
            qrSize = generateQrMatrix("abeta://pay/upi?pa=merchant@abeta&am=42.50&tr=ORD-$idx").size
        }
        return qrSize to start.elapsedNow().inWholeMilliseconds
    }

    private suspend fun measureBoundedCacheEviction(
        clock: TimeSource.Monotonic,
        dispatcher: CoroutineDispatcher,
    ): Long {
        val store = InMemoryKeyValueStore()
        val fakeClock = MutableClock(1_000L)
        val repo =
            CachedScreenRepository(
                remote =
                    ScreenRepository { id ->
                        AppResult.Success(PageResponse(pageId = id, title = "Screen $id"))
                    },
                store = store,
                clock = fakeClock,
                policy = ScreenCachePolicy.CACHE_FIRST,
                ioDispatcher = dispatcher,
                maxCachedScreens = CACHE_CAP,
            )
        val start = clock.markNow()
        repeat(CACHE_WRITES) { idx ->
            fakeClock.advanceByMillis(10L)
            assertIs<AppResult.Success<PageResponse>>(repo.fetchScreen("screen_$idx"))
        }
        val elapsedMs = start.elapsedNow().inWholeMilliseconds
        assertEquals(CACHE_CAP, store.keys().size, "CachedScreenRepository must cap entries at maxCachedScreens")
        assertTrue("abeta_screen_cache:screen_0" !in store.keys(), "Oldest screen should have been evicted")
        assertTrue("abeta_screen_cache:screen_99" in store.keys(), "Newest screen should remain cached")
        return elapsedMs
    }

    private fun loadStoreHomeJsonOrSynthesize(): String {
        val candidates =
            listOf(
                File("../bff/testdata/golden/store_home.json"),
                File("bff/testdata/golden/store_home.json"),
                File("../../bff/testdata/golden/store_home.json"),
            )
        val golden = candidates.firstOrNull { it.exists() }
        if (golden != null) {
            return golden.readText()
        }
        val cards =
            List(12) { idx ->
                val model =
                    ProductCardSnippetData(
                        productId = "prod_$idx",
                        title = TextAtom(text = "Fresh Produce #$idx"),
                        price = TextAtom(text = "$4.50"),
                        unitPriceCents = 450,
                        stepper = StepperAtom(fieldId = "qty_$idx", quantity = if (idx == 0) 1 else 0),
                    )
                SnippetEnvelope(
                    snippetId = "card_$idx",
                    snippetType = SnippetTypes.PRODUCT_CARD,
                    data = SduiJson.encodeToJsonElement(ProductCardSnippetData.serializer(), model) as JsonObject,
                )
            }
        val syntheticPage =
            PageResponse(
                pageId = "store-home-synthetic",
                title = "Abeta Fresh",
                snippets = cards,
                floatingCart =
                    FloatingCartSpec(
                        label = "1 item · $4.50",
                        cta = ButtonAtom(label = "Checkout"),
                        freeDeliveryThresholdCents = 1500,
                    ),
            )
        return SduiJson.encodeToString(PageResponse.serializer(), syntheticPage)
    }

    private companion object {
        const val PROBE_SNIPPET_TYPE = "recomp_probe"
        const val DECODE_ITERATIONS = 200
        const val CART_ITERATIONS = 200
        const val QR_ITERATIONS = 40
        const val CACHE_CAP = 64
        const val CACHE_WRITES = 100
        const val BENCHMARK_CEILING_MS = 5_000L

        val PNG_1X1_RGBA_BYTES: ByteArray =
            byteArrayOf(
                137.toByte(),
                80,
                78,
                71,
                13,
                10,
                26,
                10,
                0,
                0,
                0,
                13,
                73,
                72,
                68,
                82,
                0,
                0,
                0,
                1,
                0,
                0,
                0,
                1,
                8,
                6,
                0,
                0,
                0,
                31,
                21,
                196.toByte(),
                137.toByte(),
                0,
                0,
                0,
                13,
                73,
                68,
                65,
                84,
                120,
                156.toByte(),
                99,
                248.toByte(),
                207.toByte(),
                192.toByte(),
                240.toByte(),
                31,
                0,
                5,
                0,
                1,
                255.toByte(),
                137.toByte(),
                153.toByte(),
                61,
                29,
                0,
                0,
                0,
                0,
                73,
                69,
                78,
                68,
                174.toByte(),
                66,
                96,
                130.toByte(),
            )
    }
}

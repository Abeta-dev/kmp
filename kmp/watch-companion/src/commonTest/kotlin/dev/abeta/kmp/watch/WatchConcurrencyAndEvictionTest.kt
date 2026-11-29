package dev.abeta.kmp.watch

import dev.abeta.kmp.actions.codec.BuiltInActionDecoders
import dev.abeta.kmp.actions.handler.ActionDispatcher
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.actions.handler.BuiltInActionHandlers
import dev.abeta.kmp.actions.handler.DefaultActionDispatcher
import dev.abeta.kmp.actions.model.ActionContext
import dev.abeta.kmp.actions.model.ActionTypes
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.CardSnippetData
import dev.abeta.kmp.contracts.ComposedBlockSnippetData
import dev.abeta.kmp.contracts.ComposedNode
import dev.abeta.kmp.contracts.ComposedNodeKind
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.contracts.SnippetTypes
import dev.abeta.kmp.contracts.StatTileAtom
import dev.abeta.kmp.contracts.TabItemSpec
import dev.abeta.kmp.contracts.TabsSnippetData
import dev.abeta.kmp.contracts.TextAtom
import dev.abeta.kmp.core.platform.ConnectivityMonitor
import dev.abeta.kmp.core.platform.ConnectivityStatus
import dev.abeta.kmp.core.platform.RecordingHapticEngine
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.storage.InMemoryKeyValueStore
import dev.abeta.kmp.network.client.HttpClientFactory
import dev.abeta.kmp.network.client.KtorHttpTransport
import dev.abeta.kmp.network.config.NetworkConfig
import dev.abeta.kmp.network.config.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WatchConcurrencyAndEvictionTest {
    @Test
    fun navigatingCancelsInFlightScreenAActionAndBlocksStaleOutcomes() =
        runTest(StandardTestDispatcher()) {
            val haptics = RecordingHapticEngine()
            val actionStarted = CompletableDeferred<Unit>()
            val actionRelease = CompletableDeferred<Unit>()
            val nonCancellableDispatcher =
                buildSlowNonCancellableDispatcher(
                    actionStarted = actionStarted,
                    actionRelease = actionRelease,
                )
            val controller =
                WatchCompanionController(
                    pageSource = WatchPageSource { id -> AppResult.Success(PageResponse(pageId = id, title = id)) },
                    actionDispatcher = nonCancellableDispatcher,
                    scope = this,
                    hapticEngine = haptics,
                )

            controller.loadScreen("screen-a").join()
            val staleActionJob = controller.onAction(ActionRef(id = "slow_a", type = ActionTypes.CALL_API))
            actionStarted.await()

            controller.loadScreen("screen-b").join()
            assertTrue(staleActionJob.isCancelled)

            actionRelease.complete(Unit)
            staleActionJob.join()
            advanceUntilIdle()

            val ready = assertIs<WatchUiState.Ready>(controller.uiState.value)
            assertEquals("screen-b", ready.page.pageId)
            assertNull(ready.activeToast)
            assertNull(ready.lastHaptic)
            assertTrue(haptics.performed.isEmpty())
        }

    @Test
    fun observeConnectivityIsReferenceCountedAndRollsBackOnStartFailure() =
        runTest(StandardTestDispatcher()) {
            val monitor = CountingConnectivityMonitor()
            val controller =
                WatchCompanionController(
                    pageSource = WatchPageSource { id -> AppResult.Success(PageResponse(pageId = id, title = id)) },
                    actionDispatcher = createDispatcher(),
                    scope = this,
                    connectivityMonitor = monitor,
                )
            controller.loadScreen("watch-status").join()

            monitor.failNextStart = true
            assertFailsWith<IllegalStateException> {
                controller.observeConnectivity()
            }
            assertEquals(1, monitor.startCalls)
            assertEquals(0, monitor.stopCalls)

            monitor.failNextStart = false
            val first = launch { controller.observeConnectivity() }
            val second = launch { controller.observeConnectivity() }
            advanceUntilIdle()
            assertEquals(2, monitor.startCalls)
            assertEquals(0, monitor.stopCalls)

            first.cancel()
            advanceUntilIdle()
            assertEquals(0, monitor.stopCalls)

            monitor.setStatus(ConnectivityStatus.OFFLINE)
            advanceUntilIdle()
            assertTrue(assertIs<WatchUiState.Ready>(controller.uiState.value).page.isOffline)

            second.cancel()
            advanceUntilIdle()
            assertEquals(1, monitor.stopCalls)
        }

    @Test
    fun watchKoinModuleCancelsInternalScopeOnlyAndPreservesExternalScope() =
        runTest(StandardTestDispatcher()) {
            val internalApp =
                koinApplication {
                    modules(
                        createWatchCompanionModule(
                            keyValueStore = InMemoryKeyValueStore(),
                            pageSource = WatchOfflineStarterDefaults.createStarterPageSource(),
                            apiCallExecutor = offlineWatchStarterApiExecutor(),
                        ),
                    )
                }
            val internalScope = internalApp.koin.get<CoroutineScope>()
            assertTrue(internalScope.isActive)
            internalApp.close()
            assertFalse(internalScope.isActive)

            val externalApp =
                koinApplication {
                    modules(
                        createWatchCompanionModule(
                            scope = this@runTest,
                            keyValueStore = InMemoryKeyValueStore(),
                            pageSource = WatchOfflineStarterDefaults.createStarterPageSource(),
                            apiCallExecutor = offlineWatchStarterApiExecutor(),
                        ),
                    )
                }
            val resolvedExternal = externalApp.koin.get<CoroutineScope>()
            externalApp.close()
            assertTrue(resolvedExternal.isActive)
        }

    @Test
    fun mapperDisambiguatesDuplicateMetricAndCardIdsAcrossTabsAndComposedBlocks() {
        val mapped = WatchScreenMapper().map(buildDuplicateIdPage())
        val allIds = mapped.metrics.map { it.id } + mapped.cards.map { it.id }
        assertEquals(allIds.size, allIds.toSet().size)
        assertEquals(listOf("dup_stat", "dup_stat_2"), mapped.metrics.map { it.id })
        assertEquals(
            listOf("dup_card", "dup_card_2", "dup_card_2_2", "dup_card_3", "dup_stat_3"),
            mapped.cards.map { it.id },
        )
    }

    @Test
    fun remoteWatchPageSourceEvictsLeastRecentlyUsedScreenBeyondBound() =
        runTest(StandardTestDispatcher()) {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val cacheStore = InMemoryKeyValueStore()
            val engine = buildLruMockEngine()
            val client =
                HttpClientFactory.create(
                    config = NetworkConfig(baseUrl = "https://bff.abeta.dev", retry = RetryPolicy(maxRetries = 0)),
                    json = SduiJson,
                    engine = engine,
                )
            try {
                val source =
                    RemoteWatchPageSource(
                        httpTransport = KtorHttpTransport(httpClient = client, json = SduiJson),
                        cacheStore = cacheStore,
                        ioDispatcher = dispatcher,
                        maxCachedScreens = 2,
                    )

                assertIs<AppResult.Success<PageResponse>>(source.fetchPage("screen-1"))
                assertIs<AppResult.Success<PageResponse>>(source.fetchPage("screen-2"))
                assertIs<AppResult.Success<PageResponse>>(source.fetchPage("screen-1"))
                assertIs<AppResult.Success<PageResponse>>(source.fetchPage("screen-3"))

                val cachedKeys = cacheStore.keys().filter { it.startsWith("watch_screen_cache:") }.toSet()
                assertEquals(
                    setOf("watch_screen_cache:screen-1", "watch_screen_cache:screen-3"),
                    cachedKeys,
                )
            } finally {
                client.close()
            }
        }

    private fun buildSlowNonCancellableDispatcher(
        actionStarted: CompletableDeferred<Unit>,
        actionRelease: CompletableDeferred<Unit>,
    ): ActionDispatcher =
        object : ActionDispatcher {
            override suspend fun dispatch(
                action: ActionRef,
                context: ActionContext,
            ): List<AppResult<ActionOutcome>> {
                actionStarted.complete(Unit)
                withContext(NonCancellable) {
                    actionRelease.await()
                }
                return listOf(
                    AppResult.Success(ActionOutcome.ToastRequested(message = "Stale Screen A toast")),
                    AppResult.Success(
                        ActionOutcome.ApiCallResult(
                            endpoint = "/api/v1/orders/express",
                            method = "POST",
                            isSuccess = true,
                        ),
                    ),
                    AppResult.Success(ActionOutcome.NavigationRequested(route = "hijack-screen")),
                )
            }
        }

    private fun buildDuplicateIdPage(): PageResponse {
        val dupTab1 = cardEnvelope("dup_card", "Tab 1 Card")
        val dupTab2 = cardEnvelope("dup_card", "Tab 2 Card")
        val dupTab3 = cardEnvelope("dup_card", "Tab 3 Card")
        val preExistingSuffix = cardEnvelope("dup_card_2", "Explicit Suffix")
        val tabs =
            envelope(
                "tabs_dup",
                SnippetTypes.TABS,
                TabsSnippetData(
                    tabs =
                        listOf(
                            TabItemSpec(id = "t1", title = "One", snippets = listOf(dupTab1)),
                            TabItemSpec(
                                id = "t2",
                                title = "Two",
                                snippets = listOf(dupTab2, preExistingSuffix, dupTab3),
                            ),
                        ),
                ),
            )
        return PageResponse(
            pageId = "dup-page",
            title = "Duplicates",
            snippets = listOf(tabs, buildDuplicateComposedBlock()),
        )
    }

    private fun buildDuplicateComposedBlock(): SnippetEnvelope =
        envelope(
            "dup_stat",
            SnippetTypes.COMPOSED_BLOCK,
            ComposedBlockSnippetData(
                blockId = "b_dup",
                root =
                    ComposedNode(
                        kind = ComposedNodeKind.COLUMN,
                        children =
                            listOf(
                                ComposedNode(
                                    nodeId = "dup_stat",
                                    kind = ComposedNodeKind.STAT_TILE,
                                    statTile = StatTileAtom(label = "KPI 1", value = "10"),
                                ),
                                ComposedNode(
                                    nodeId = "dup_stat",
                                    kind = ComposedNodeKind.STAT_TILE,
                                    statTile = StatTileAtom(label = "KPI 2", value = "20"),
                                ),
                                ComposedNode(
                                    kind = ComposedNodeKind.TEXT,
                                    text = TextAtom(text = "Composed Card"),
                                ),
                            ),
                    ),
            ),
        )

    private fun buildLruMockEngine(): MockEngine =
        MockEngine { request ->
            val screenId = request.url.encodedPath.substringAfterLast('/')
            val expectedEtag = "\"etag-$screenId\""
            if (request.headers[HttpHeaders.IfNoneMatch] == expectedEtag) {
                respond(
                    content = "",
                    status = HttpStatusCode.NotModified,
                    headers = headersOf(HttpHeaders.ETag, expectedEtag),
                )
            } else {
                respond(
                    content = """{"success":true,"data":{"page_id":"$screenId","title":"Title $screenId"}}""",
                    status = HttpStatusCode.OK,
                    headers =
                        headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                            HttpHeaders.ETag to listOf(expectedEtag),
                        ),
                )
            }
        }

    private fun createDispatcher(): DefaultActionDispatcher =
        DefaultActionDispatcher(
            decoderRegistry = BuiltInActionDecoders.createDefaultRegistry(),
            actionRegistry = BuiltInActionHandlers.createDefaultRegistry(offlineWatchStarterApiExecutor()),
        )

    private fun cardEnvelope(
        id: String,
        title: String,
    ): SnippetEnvelope = envelope(id, SnippetTypes.CARD, CardSnippetData(title = TextAtom(text = title)))

    private inline fun <reified T> envelope(
        id: String,
        type: String,
        payload: T,
    ): SnippetEnvelope =
        SnippetEnvelope(
            snippetId = id,
            snippetType = type,
            data = SduiJson.encodeToJsonElement(kotlinx.serialization.serializer<T>(), payload) as JsonObject,
        )
}

private class CountingConnectivityMonitor(
    initialStatus: ConnectivityStatus = ConnectivityStatus.ONLINE,
) : ConnectivityMonitor {
    private val _status = MutableStateFlow(initialStatus)
    override val status: StateFlow<ConnectivityStatus> = _status.asStateFlow()

    var startCalls: Int = 0
        private set
    var stopCalls: Int = 0
        private set
    var failNextStart: Boolean = false

    override fun start() {
        startCalls += 1
        if (failNextStart) {
            error("Simulated connectivity start failure")
        }
    }

    override fun stop() {
        stopCalls += 1
    }

    fun setStatus(nextStatus: ConnectivityStatus) {
        _status.value = nextStatus
    }
}

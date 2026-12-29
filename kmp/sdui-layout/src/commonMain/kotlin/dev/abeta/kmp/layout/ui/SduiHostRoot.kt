package dev.abeta.kmp.layout.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.actions.handler.ApiCallExecutor
import dev.abeta.kmp.actions.model.ActionContext
import dev.abeta.kmp.actions.model.CallApiPayload
import dev.abeta.kmp.atoms.atoms.LocalImageRenderer
import dev.abeta.kmp.atoms.atoms.UiImageRenderer
import dev.abeta.kmp.atoms.modifiers.UiHapticKind
import dev.abeta.kmp.contracts.CardSnippetData
import dev.abeta.kmp.contracts.HeaderSnippetData
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.contracts.SnippetTypes
import dev.abeta.kmp.contracts.TextAtom
import dev.abeta.kmp.contracts.ToolbarSpec
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.logging.KermitAppLogger
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.layout.di.createSduiKoinModule
import dev.abeta.kmp.layout.engine.LayoutController
import dev.abeta.kmp.layout.engine.LayoutUiState
import dev.abeta.kmp.layout.engine.SduiLayoutViewModel
import dev.abeta.kmp.layout.platform.PlatformBridgeBundle
import dev.abeta.kmp.layout.platform.rememberUiHapticCallback
import dev.abeta.kmp.layout.repository.ScreenRepository
import dev.abeta.kmp.layout.snippet.CustomSlotRegistry
import dev.abeta.kmp.layout.snippet.SnippetRegistry
import dev.abeta.kmp.network.ports.AuthTokenProvider
import dev.abeta.kmp.tokens.DesignTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication

private const val DEFAULT_PREVIEW_BASE_URL = "http://localhost:8080"
private const val HTTP_OK = 200
private const val MAX_BACK_STACK_DEPTH = 64

/**
 * Networking options forwarded from hosted SDUI roots to `createSduiKoinModule`.
 *
 * @property authTokenProvider Bearer token source attached to same-origin BFF requests (with 401 refresh).
 * @property extraHeaders Static headers attached to every same-origin BFF request (e.g. tenant or API keys).
 * @property certificatePins Hostname pattern to `sha256/...` SPKI pins enforced by the platform HTTP engine.
 */
internal data class HostedNetworkOptions(
    val authTokenProvider: AuthTokenProvider? = null,
    val extraHeaders: Map<String, String> = emptyMap(),
    val certificatePins: Map<String, List<String>> = emptyMap(),
)

/**
 * Strips auth/header/pin configuration when [resolvedBaseUrl] is `null` (`offlinePreview = true`)
 * so host credentials are never attached to the localhost preview placeholder URL.
 */
internal fun HostedNetworkOptions.forResolvedBaseUrl(resolvedBaseUrl: String?): HostedNetworkOptions =
    if (resolvedBaseUrl != null) this else HostedNetworkOptions()

/**
 * Validates the hosted root base URL: returns the trimmed URL, or `null` for the bundled offline demo
 * screens when [offlinePreview] is explicitly `true`.
 *
 * @throws IllegalArgumentException when [bffBaseUrl] is blank and [offlinePreview] is `false`.
 */
internal fun resolveHostedBaseUrl(
    bffBaseUrl: String?,
    offlinePreview: Boolean,
): String? {
    val resolved = bffBaseUrl?.trim()?.takeIf { it.isNotEmpty() }
    require(resolved != null || offlinePreview) {
        "SduiHostedRoot requires a non-blank bffBaseUrl. Pass offlinePreview = true to render the bundled " +
            "offline demo screens instead of a live Go SDUI BFF."
    }
    return resolved
}

/**
 * Reusable self-contained Koin-backed SDUI host composable shared across iOS, iPadOS, macOS,
 * Desktop, and Web entrypoints.
 *
 * [bffBaseUrl] is required unless [offlinePreview] is `true`, in which case a blank URL renders the
 * bundled offline demo screens (a blank URL no longer silently switches to demo content).
 * [authTokenProvider], [extraHeaders], and [certificatePins] configure the shared BFF HTTP client
 * (bearer auth with refresh, same-origin static headers, and SPKI certificate pinning).
 *
 * @throws IllegalArgumentException when [bffBaseUrl] is blank and [offlinePreview] is `false`.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
fun SduiHostedRoot(
    screenId: String = "home",
    bffBaseUrl: String? = null,
    logger: AppLogger? = null,
    platformLabel: String = "KMP",
    isWatch: Boolean = false,
    customSlotRegistry: CustomSlotRegistry = CustomSlotRegistry.Empty,
    authTokenProvider: AuthTokenProvider? = null,
    extraHeaders: Map<String, String> = emptyMap(),
    certificatePins: Map<String, List<String>> = emptyMap(),
    offlinePreview: Boolean = false,
) {
    val coroutineScope = rememberCoroutineScope()
    val effectiveLogger = logger ?: remember { KermitAppLogger() }
    val resolvedBaseUrl = resolveHostedBaseUrl(bffBaseUrl, offlinePreview)
    val networkOptions =
        remember(authTokenProvider, extraHeaders, certificatePins) {
            HostedNetworkOptions(authTokenProvider, extraHeaders, certificatePins)
        }
    val holder =
        remember(resolvedBaseUrl, effectiveLogger, platformLabel, customSlotRegistry, networkOptions) {
            createHostedSduiHolder(
                resolvedBaseUrl = resolvedBaseUrl,
                coroutineScope = coroutineScope,
                logger = effectiveLogger,
                platformLabel = platformLabel,
                customSlotRegistry = customSlotRegistry,
                networkOptions = networkOptions,
            )
        }

    DisposableEffect(holder) {
        onDispose { holder.closeOnce() }
    }

    val uiState by holder.controller.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(holder.controller) {
        holder.controller.observeConnectivity()
    }
    LaunchedEffect(holder.controller, screenId) {
        holder.loadRootScreen(screenId)
    }

    SduiHostedScreenContent(
        holder = holder,
        uiState = uiState,
        isWatch = isWatch,
        darkTheme = isSystemInDarkTheme(),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
internal fun SduiHandleHostedRoot(
    screenFlow: StateFlow<String>,
    deepLinkFlow: MutableStateFlow<Pair<Long, String>?>,
    bffBaseUrl: String?,
    logger: AppLogger,
    platformLabel: String,
    initialDarkTheme: Boolean = false,
    onCloseReady: (() -> Unit) -> Unit = {},
    networkOptions: HostedNetworkOptions = HostedNetworkOptions(),
    offlinePreview: Boolean = false,
) {
    val coroutineScope = rememberCoroutineScope()
    val resolvedBaseUrl = resolveHostedBaseUrl(bffBaseUrl, offlinePreview)
    val holder =
        remember(resolvedBaseUrl, logger, platformLabel, networkOptions) {
            createHostedSduiHolder(
                resolvedBaseUrl = resolvedBaseUrl,
                coroutineScope = coroutineScope,
                logger = logger,
                platformLabel = platformLabel,
                customSlotRegistry = CustomSlotRegistry.Empty,
                networkOptions = networkOptions,
            )
        }

    DisposableEffect(holder) {
        onCloseReady(holder::closeOnce)
        onDispose { holder.closeOnce() }
    }

    val activeScreenId by screenFlow.collectAsStateWithLifecycle()
    val pendingDeepLink by deepLinkFlow.collectAsStateWithLifecycle()
    val uiState by holder.controller.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(holder.controller) {
        holder.controller.observeConnectivity()
    }
    LaunchedEffect(holder.controller, activeScreenId) {
        if (pendingDeepLink == null) {
            holder.loadRootScreen(activeScreenId)
        }
    }
    LaunchedEffect(holder.controller, pendingDeepLink) {
        val deepLink = pendingDeepLink ?: return@LaunchedEffect
        val handled = holder.controller.handleDeepLink(deepLink.second)
        if (handled == null) {
            holder.loadRootScreen(activeScreenId)
        }
        deepLinkFlow.compareAndSet(deepLink, null)
    }

    SduiHostedScreenContent(
        holder = holder,
        uiState = uiState,
        isWatch = false,
        darkTheme = if (initialDarkTheme) true else isSystemInDarkTheme(),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName")
private fun SduiHostedScreenContent(
    holder: HostedSduiHolder,
    uiState: LayoutUiState,
    isWatch: Boolean,
    darkTheme: Boolean,
) {
    val capabilities = holder.platformBridges.capabilities
    val hapticCallback = holder.platformBridges.hapticEngine.rememberUiHapticCallback()
    DesignTheme(
        darkTheme = darkTheme,
        reducedMotion = capabilities.isReducedMotionPreferred,
    ) {
        CompositionLocalProvider(LocalImageRenderer provides holder.imageRenderer) {
            SduiScreen(
                state = uiState,
                snippetRegistry = holder.snippetRegistry,
                onAction = holder.controller::onAction,
                onFormValueChange = holder.controller::onFormFieldChanged,
                onRetry = { holder.controller.retry() },
                onDismissOverlay = holder.controller::dismissOverlay,
                onDismissToast = holder.controller::dismissToast,
                onDismissFeedback = holder.controller::dismissFeedback,
                onSnippetImpression = holder.controller::onSnippetImpression,
                onLoadMore = { holder.controller.loadMore() },
                isWatch = isWatch,
                onHaptic = hapticCallback,
                onNodeImpression = holder.controller::onNodeImpression,
                customSlotRegistry = holder.customSlotRegistry,
            )
        }
    }
}

/**
 * Lifecycle-aware SDUI host composable bound to a caller-managed [SduiLayoutViewModel], collecting
 * UI state via [collectAsStateWithLifecycle] so Android configuration changes preserve active screen,
 * cart, and form state cleanly.
 */
@Composable
@Suppress("ktlint:standard:function-naming", "FunctionName", "LongParameterList")
fun SduiHostedRoot(
    viewModel: SduiLayoutViewModel,
    snippetRegistry: SnippetRegistry,
    imageRenderer: UiImageRenderer,
    screenId: String? = null,
    isWatch: Boolean = false,
    onHaptic: ((UiHapticKind) -> Unit)? = null,
    customSlotRegistry: CustomSlotRegistry = CustomSlotRegistry.Empty,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.observeConnectivity()
    }
    LaunchedEffect(viewModel, screenId) {
        val target = screenId?.trim()?.takeIf { it.isNotEmpty() }
        if (target != null && viewModel.lastLoadedScreenId != target) {
            viewModel.loadScreen(target)
        }
    }

    val capabilities = viewModel.capabilities
    DesignTheme(
        darkTheme = isSystemInDarkTheme(),
        reducedMotion = capabilities.isReducedMotionPreferred,
    ) {
        CompositionLocalProvider(LocalImageRenderer provides imageRenderer) {
            SduiScreen(
                state = uiState,
                snippetRegistry = snippetRegistry,
                onAction = viewModel::onAction,
                onFormValueChange = viewModel::onFormFieldChanged,
                onRetry = { viewModel.retry() },
                onDismissOverlay = viewModel::dismissOverlay,
                onDismissToast = viewModel::dismissToast,
                onDismissFeedback = viewModel::dismissFeedback,
                onSnippetImpression = viewModel::onSnippetImpression,
                onLoadMore = { viewModel.loadMore() },
                isWatch = isWatch,
                onHaptic = onHaptic,
                onNodeImpression = viewModel::onNodeImpression,
                customSlotRegistry = customSlotRegistry,
            )
        }
    }
}

@Suppress("LongParameterList")
private fun createHostedSduiHolder(
    resolvedBaseUrl: String?,
    coroutineScope: CoroutineScope,
    logger: AppLogger,
    platformLabel: String,
    customSlotRegistry: CustomSlotRegistry,
    networkOptions: HostedNetworkOptions,
): HostedSduiHolder {
    var controllerRef: LayoutController? = null
    val backStack = ArrayDeque<String>()
    val platformBridges = PlatformBridgeBundle.createPlatformDefault()
    val effectiveNetworkOptions = networkOptions.forResolvedBaseUrl(resolvedBaseUrl)
    val koinApp =
        koinApplication {
            modules(
                createSduiKoinModule(
                    baseUrl = resolvedBaseUrl ?: DEFAULT_PREVIEW_BASE_URL,
                    scope = coroutineScope,
                    logger = logger,
                    platformBridges = platformBridges,
                    customSlotRegistry = customSlotRegistry,
                    authTokenProvider = effectiveNetworkOptions.authTokenProvider,
                    defaultHeaders = effectiveNetworkOptions.extraHeaders,
                    certificatePins = effectiveNetworkOptions.certificatePins,
                    remoteScreenRepository =
                        if (resolvedBaseUrl == null) {
                            OfflineStarterScreenRepository(platformLabel = platformLabel)
                        } else {
                            null
                        },
                    apiCallExecutor =
                        if (resolvedBaseUrl == null) {
                            OfflineStarterApiExecutor()
                        } else {
                            null
                        },
                    navigationListener = { nav ->
                        navigateWithBackStack(backStack, nav.route, nav.clearBackStack, controllerRef)
                    },
                    backListener = { back ->
                        popBackStackAndLoad(backStack, back.steps, controllerRef)
                    },
                ),
            )
        }
    val controller = koinApp.koin.get<LayoutController>()
    controllerRef = controller
    return HostedSduiHolder(
        koinApp = koinApp,
        controller = controller,
        platformBridges = platformBridges,
        backStack = backStack,
    )
}

private fun navigateWithBackStack(
    backStack: ArrayDeque<String>,
    rawRoute: String,
    clearBackStack: Boolean,
    controller: LayoutController?,
) {
    val target = rawRoute.trim().removePrefix("/screens/").removePrefix("/")
    if (target.isEmpty()) return
    if (clearBackStack) backStack.clear()
    if (backStack.lastOrNull() != target) {
        while (backStack.size >= MAX_BACK_STACK_DEPTH) {
            backStack.removeFirst()
        }
        backStack.addLast(target)
    }
    controller?.loadScreen(target)
}

private fun popBackStackAndLoad(
    backStack: ArrayDeque<String>,
    steps: Int,
    controller: LayoutController?,
) {
    if (backStack.size <= 1) return
    repeat(steps.coerceAtLeast(1)) {
        if (backStack.size > 1) backStack.removeLast()
    }
    backStack.lastOrNull()?.let { controller?.loadScreen(it) }
}

private class HostedSduiHolder(
    val koinApp: KoinApplication,
    val controller: LayoutController,
    val platformBridges: PlatformBridgeBundle,
    private val backStack: ArrayDeque<String>,
) {
    val snippetRegistry: SnippetRegistry = koinApp.koin.get()
    val customSlotRegistry: CustomSlotRegistry = koinApp.koin.get()
    val imageRenderer: UiImageRenderer = koinApp.koin.get()
    private val closed = MutableStateFlow(false)

    fun loadRootScreen(screenId: String) {
        val cleanId = screenId.trim().removePrefix("/screens/").removePrefix("/")
        val target = cleanId.ifEmpty { screenId }
        backStack.clear()
        backStack.addLast(target)
        controller.loadScreen(target)
    }

    fun closeOnce() {
        if (closed.compareAndSet(expect = false, update = true)) {
            koinApp.close()
        }
    }
}

private class OfflineStarterScreenRepository(
    private val platformLabel: String,
) : ScreenRepository {
    override suspend fun fetchScreen(screenId: String): AppResult<PageResponse> {
        val headerData =
            SduiJson.encodeToJsonElement(
                HeaderSnippetData.serializer(),
                HeaderSnippetData(
                    title = TextAtom(text = "Abeta SDUI Kit · $platformLabel"),
                    subtitle = TextAtom(text = "Screen '$screenId' running in offline preview mode"),
                ),
            ) as JsonObject
        val cardData =
            SduiJson.encodeToJsonElement(
                CardSnippetData.serializer(),
                CardSnippetData(
                    title = TextAtom(text = "Ready for BFF streaming"),
                    description = TextAtom(text = "Offline preview mode. Pass bffBaseUrl to connect to a live BFF."),
                ),
            ) as JsonObject
        return AppResult.Success(
            PageResponse(
                pageId = screenId,
                title = "Abeta SDUI · $platformLabel",
                toolbar = ToolbarSpec(title = TextAtom(text = "Abeta SDUI · $platformLabel")),
                snippets =
                    listOf(
                        SnippetEnvelope(
                            snippetId = "preview_header",
                            snippetType = SnippetTypes.HEADER,
                            data = headerData,
                        ),
                        SnippetEnvelope(
                            snippetId = "preview_card",
                            snippetType = SnippetTypes.CARD,
                            data = cardData,
                        ),
                    ),
            ),
        )
    }
}

private class OfflineStarterApiExecutor : ApiCallExecutor {
    override suspend fun execute(
        payload: CallApiPayload,
        context: ActionContext,
    ): AppResult<ActionOutcome.ApiCallResult> =
        AppResult.Success(
            ActionOutcome.ApiCallResult(
                endpoint = payload.endpoint,
                method = payload.method,
                isSuccess = true,
                statusCode = HTTP_OK,
                responseBody = buildJsonObject { put("status", "ok") },
            ),
        )
}

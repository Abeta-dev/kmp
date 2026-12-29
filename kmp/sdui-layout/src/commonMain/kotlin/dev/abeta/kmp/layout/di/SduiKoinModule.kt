package dev.abeta.kmp.layout.di

import dev.abeta.kmp.actions.codec.ActionDecoderRegistry
import dev.abeta.kmp.actions.codec.BuiltInActionDecoders
import dev.abeta.kmp.actions.handler.ActionDispatcher
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.actions.handler.ActionRegistry
import dev.abeta.kmp.actions.handler.ApiCallExecutor
import dev.abeta.kmp.actions.handler.BuiltInActionHandlers
import dev.abeta.kmp.actions.handler.DefaultActionDispatcher
import dev.abeta.kmp.actions.model.ActionContext
import dev.abeta.kmp.analytics.AnalyticsTracker
import dev.abeta.kmp.analytics.LoggerAnalyticsTracker
import dev.abeta.kmp.atoms.atoms.UiImageRenderer
import dev.abeta.kmp.contracts.SduiJson
import dev.abeta.kmp.core.coroutines.DefaultDispatcherProvider
import dev.abeta.kmp.core.coroutines.ioDispatcher
import dev.abeta.kmp.core.identity.RandomUuidGenerator
import dev.abeta.kmp.core.identity.UuidGenerator
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.logging.KermitAppLogger
import dev.abeta.kmp.core.platform.AudioCapturePort
import dev.abeta.kmp.core.platform.ClipboardPort
import dev.abeta.kmp.core.platform.ConnectivityMonitor
import dev.abeta.kmp.core.platform.DesktopSystemPort
import dev.abeta.kmp.core.platform.ExternalLauncherPort
import dev.abeta.kmp.core.platform.FilePickerPort
import dev.abeta.kmp.core.platform.HapticEngine
import dev.abeta.kmp.core.platform.LocationPort
import dev.abeta.kmp.core.platform.PermissionPort
import dev.abeta.kmp.core.platform.PlatformCapabilities
import dev.abeta.kmp.core.platform.PushNotificationPort
import dev.abeta.kmp.core.platform.SharePort
import dev.abeta.kmp.core.platform.SpeechToTextPort
import dev.abeta.kmp.core.security.BiometricAuthenticator
import dev.abeta.kmp.core.security.SecureKeyValueStore
import dev.abeta.kmp.core.storage.KeyValueStore
import dev.abeta.kmp.core.time.Clock
import dev.abeta.kmp.core.time.SystemClock
import dev.abeta.kmp.layout.analytics.RemoteBffAnalyticsTracker
import dev.abeta.kmp.layout.engine.LayoutController
import dev.abeta.kmp.layout.engine.OfflineActionCoordinator
import dev.abeta.kmp.layout.media.ImageBytesFetcher
import dev.abeta.kmp.layout.media.KtorImageBytesFetcher
import dev.abeta.kmp.layout.media.KtorImageRenderer
import dev.abeta.kmp.layout.platform.PlatformBridgeBundle
import dev.abeta.kmp.layout.repository.CachedScreenRepository
import dev.abeta.kmp.layout.repository.RemoteApiCallExecutor
import dev.abeta.kmp.layout.repository.RemoteScreenManifestRepository
import dev.abeta.kmp.layout.repository.RemoteScreenRepository
import dev.abeta.kmp.layout.repository.ScreenCachePolicy
import dev.abeta.kmp.layout.repository.ScreenManifestRepository
import dev.abeta.kmp.layout.repository.ScreenRepository
import dev.abeta.kmp.layout.snippet.BuiltInSnippetModule
import dev.abeta.kmp.layout.snippet.CustomSlotRegistry
import dev.abeta.kmp.layout.snippet.SnippetRegistry
import dev.abeta.kmp.network.client.HttpClientFactory
import dev.abeta.kmp.network.client.HttpTransport
import dev.abeta.kmp.network.client.KtorHttpTransport
import dev.abeta.kmp.network.config.NetworkConfig
import dev.abeta.kmp.network.ports.AuthTokenProvider
import dev.abeta.kmp.network.ports.CsrfTokenProvider
import dev.abeta.kmp.network.sse.KtorSseTransport
import dev.abeta.kmp.network.sse.SseTransport
import dev.abeta.kmp.state.flags.FeatureFlagProvider
import dev.abeta.kmp.state.flags.PersistentFeatureFlagStore
import dev.abeta.kmp.state.preferences.DefaultPreferenceStore
import dev.abeta.kmp.state.preferences.PreferenceStore
import dev.abeta.kmp.state.session.PersistentSessionStore
import dev.abeta.kmp.state.session.SessionStore
import dev.abeta.kmp.state.storage.createDiskKeyValueStore
import dev.abeta.kmp.state.storage.createPersistentKeyValueStore
import dev.abeta.kmp.state.sync.OfflineMutationQueue
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.onClose

/**
 * Creates a self-contained Koin [Module] wiring Layer 0–3 SDUI components cleanly via
 * constructor injection without global singletons.
 *
 * [authTokenProvider] attaches bearer tokens (with single-flight 401 refresh) and [defaultHeaders]
 * attaches static headers to same-origin BFF requests; [certificatePins] enables SPKI pinning.
 */
@Suppress("LongParameterList")
fun createSduiKoinModule(
    baseUrl: String = "http://localhost:8080",
    scope: CoroutineScope? = null,
    httpEngine: HttpClientEngine? = null,
    keyValueStore: KeyValueStore? = null,
    logger: AppLogger = KermitAppLogger(),
    cachePolicy: ScreenCachePolicy = ScreenCachePolicy.STALE_WHILE_REVALIDATE,
    cacheTtlMillis: Long = CachedScreenRepository.DEFAULT_TTL_MILLIS,
    navigationListener: (ActionOutcome.NavigationRequested) -> Unit = {},
    backListener: (ActionOutcome.BackRequested) -> Unit = {},
    clipboardListener: (ActionOutcome.ClipboardCopyRequested) -> Unit = {},
    isDebug: Boolean = false,
    remoteScreenRepository: ScreenRepository? = null,
    apiCallExecutor: ApiCallExecutor? = null,
    platformBridges: PlatformBridgeBundle? = null,
    certificatePins: Map<String, List<String>> = emptyMap(),
    enableRemoteAnalytics: Boolean = false,
    analyticsEndpoint: String = RemoteBffAnalyticsTracker.DEFAULT_ANALYTICS_ENDPOINT,
    csrfTokenProvider: CsrfTokenProvider? = null,
    appVersion: String? = null,
    manifestPath: String? = null,
    useDiskCacheStore: Boolean = true,
    customSlotRegistry: CustomSlotRegistry = CustomSlotRegistry.Empty,
    authTokenProvider: AuthTokenProvider? = null,
    defaultHeaders: Map<String, String> = emptyMap(),
): Module =
    module {
        registerFoundationBindings(
            scope = scope,
            keyValueStore = keyValueStore,
            logger = logger,
            enableRemoteAnalytics = enableRemoteAnalytics,
            analyticsEndpoint = analyticsEndpoint,
            appVersion = appVersion,
            useDiskCacheStore = useDiskCacheStore,
        )
        registerPlatformBridgeBindings(platformBridges = platformBridges)
        registerNetworkAndRepositoryBindings(
            baseUrl = baseUrl,
            httpEngine = httpEngine,
            isDebug = isDebug,
            cachePolicy = cachePolicy,
            cacheTtlMillis = cacheTtlMillis,
            remoteScreenRepository = remoteScreenRepository,
            apiCallExecutor = apiCallExecutor,
            certificatePins = certificatePins,
            csrfTokenProvider = csrfTokenProvider,
            appVersion = appVersion,
            manifestPath = manifestPath,
            authTokenProvider = authTokenProvider,
            defaultHeaders = defaultHeaders,
        )
        registerOrchestrationBindings(
            navigationListener = navigationListener,
            backListener = backListener,
            clipboardListener = clipboardListener,
            customSlotRegistry = customSlotRegistry,
        )
    }

private fun Module.registerPlatformBridgeBindings(platformBridges: PlatformBridgeBundle?) {
    single { platformBridges ?: PlatformBridgeBundle.createPlatformDefault() }
    single<PlatformCapabilities> { get<PlatformBridgeBundle>().capabilities }
    single<HapticEngine> { get<PlatformBridgeBundle>().hapticEngine }
    single<ClipboardPort> { get<PlatformBridgeBundle>().clipboardPort }
    single<ExternalLauncherPort> { get<PlatformBridgeBundle>().externalLauncher }
    single<SharePort> { get<PlatformBridgeBundle>().sharePort }
    single<ConnectivityMonitor> { get<PlatformBridgeBundle>().connectivityMonitor } onClose {
        it?.stop()
    }
    single<SecureKeyValueStore> { get<PlatformBridgeBundle>().secureStore }
    single<BiometricAuthenticator> { get<PlatformBridgeBundle>().biometricAuthenticator }
    single<PermissionPort> { get<PlatformBridgeBundle>().permissionPort }
    single<LocationPort> { get<PlatformBridgeBundle>().locationPort }
    single<FilePickerPort> { get<PlatformBridgeBundle>().filePickerPort }
    single<PushNotificationPort> { get<PlatformBridgeBundle>().pushNotificationPort }
    single<AudioCapturePort> { get<PlatformBridgeBundle>().audioCapturePort }
    single<SpeechToTextPort> { get<PlatformBridgeBundle>().speechToTextPort }
    single<DesktopSystemPort> { get<PlatformBridgeBundle>().desktopSystemPort }
}

@Suppress("LongParameterList")
private fun Module.registerFoundationBindings(
    scope: CoroutineScope?,
    keyValueStore: KeyValueStore?,
    logger: AppLogger,
    enableRemoteAnalytics: Boolean,
    analyticsEndpoint: String,
    appVersion: String?,
    useDiskCacheStore: Boolean,
) {
    single<Clock> { SystemClock() }
    single<UuidGenerator> { RandomUuidGenerator() }
    single<AppLogger> { logger }
    if (scope != null) {
        single<CoroutineScope> { scope }
    } else {
        single<CoroutineScope> {
            CoroutineScope(SupervisorJob() + DefaultDispatcherProvider().default)
        } onClose {
            it?.cancel()
        }
    }
    single<KeyValueStore> {
        keyValueStore
            ?: if (useDiskCacheStore) {
                createDiskKeyValueStore()
            } else {
                createPersistentKeyValueStore()
            }
    }
    registerSessionStoreBinding(logger = logger)
    single<PreferenceStore> { DefaultPreferenceStore(store = get()) }
    single<FeatureFlagProvider> { PersistentFeatureFlagStore(backingStore = get()) }
    single { OfflineMutationQueue(backingStore = get(), clock = get(), uuidGenerator = get()) }
    single {
        RemoteBffAnalyticsTracker(
            httpTransport = get(),
            backingStore = get(),
            endpointPath = analyticsEndpoint,
            sessionId = get<UuidGenerator>().nextId(),
            platform =
                get<PlatformCapabilities>()
                    .platform.kind.name
                    .lowercase(),
            appVersion = appVersion,
            clock = get(),
            uuidGenerator = get(),
            scope = get(),
            logger = get(),
        )
    } onClose {
        it?.stopPeriodicFlush()
    }
    single<AnalyticsTracker> {
        if (enableRemoteAnalytics) {
            get<RemoteBffAnalyticsTracker>()
        } else {
            LoggerAnalyticsTracker(logger = get(), clock = get())
        }
    }
}

private fun Module.registerSessionStoreBinding(logger: AppLogger) {
    val sessionWriteScopes = MutableStateFlow<Map<SessionStore, CoroutineScope>>(emptyMap())
    single<SessionStore> {
        val parentScope = get<CoroutineScope>()
        val appLogger = get<AppLogger>()
        val exceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                appLogger.warn("PersistentSessionStore", "Failed to persist session state: ${throwable.message}")
            }
        val writeScope =
            CoroutineScope(
                SupervisorJob(parentScope.coroutineContext[Job]) + ioDispatcher + exceptionHandler,
            )
        // Coalesce per-keystroke session writes off the caller's thread; sensitive form fields are
        // registered as transient by LayoutController and never reach disk.
        PersistentSessionStore(
            backingStore = get(),
            writeScope = writeScope,
        ).also { store ->
            sessionWriteScopes.update { it + (store to writeScope) }
        }
    } onClose { store ->
        if (store != null) {
            sessionWriteScopes.getAndUpdate { it - store }[store]?.cancel()
            if (store is PersistentSessionStore) {
                // flush() is a no-op when nothing is dirty, avoiding Main-thread disk I/O on clean closes.
                runCatching { store.flush() }.onFailure { throwable ->
                    logger.warn("PersistentSessionStore", "Failed to flush session on close: ${throwable.message}")
                }
            }
        }
    }
}

@Suppress("LongParameterList")
private fun Module.registerNetworkAndRepositoryBindings(
    baseUrl: String,
    httpEngine: HttpClientEngine?,
    isDebug: Boolean,
    cachePolicy: ScreenCachePolicy,
    cacheTtlMillis: Long,
    remoteScreenRepository: ScreenRepository?,
    apiCallExecutor: ApiCallExecutor?,
    certificatePins: Map<String, List<String>>,
    csrfTokenProvider: CsrfTokenProvider?,
    appVersion: String?,
    manifestPath: String?,
    authTokenProvider: AuthTokenProvider?,
    defaultHeaders: Map<String, String>,
) {
    single<HttpClient> {
        HttpClientFactory.create(
            config =
                NetworkConfig(
                    baseUrl = baseUrl,
                    isDebug = isDebug,
                    certificatePins = certificatePins,
                    defaultHeaders = defaultHeaders,
                ),
            authTokenProvider = authTokenProvider,
            json = SduiJson,
            engine = httpEngine,
        )
    } onClose {
        it?.close()
    }
    single<HttpTransport> {
        KtorHttpTransport(
            httpClient = get(),
            json = SduiJson,
            clock = get(),
            csrfTokenProvider = csrfTokenProvider,
        )
    }
    single<SseTransport> {
        KtorSseTransport(
            httpClient = get(),
            clock = get(),
        )
    }
    registerManifestBinding(manifestPath = manifestPath, cachePolicy = cachePolicy, appVersion = appVersion)
    single { RemoteScreenRepository(httpClient = get(), appVersion = appVersion) }
    single {
        CachedScreenRepository(
            remote = remoteScreenRepository ?: get<RemoteScreenRepository>(),
            store = get(),
            clock = get(),
            policy = cachePolicy,
            ttlMillis = cacheTtlMillis,
            backgroundScope = get(),
            appVersion = appVersion,
            manifestRepository = getOrNull<ScreenManifestRepository>(),
        )
    }
    single<ScreenRepository> { get<CachedScreenRepository>() }
    single<ApiCallExecutor> { apiCallExecutor ?: RemoteApiCallExecutor(httpClient = get()) }
    single<ImageBytesFetcher> { KtorImageBytesFetcher(httpClient = get()) }
    single<UiImageRenderer> { KtorImageRenderer(fetcher = get()) } onClose {
        (it as? KtorImageRenderer)?.clearCacheSync()
    }
}

private fun Module.registerManifestBinding(
    manifestPath: String?,
    cachePolicy: ScreenCachePolicy,
    appVersion: String?,
) {
    val cleanPath = resolveEffectiveManifestPath(manifestPath, cachePolicy) ?: return
    single<ScreenManifestRepository> {
        RemoteScreenManifestRepository(
            httpClient = get(),
            manifestPath = cleanPath,
            appVersion = appVersion,
        )
    }
}

private fun resolveEffectiveManifestPath(
    manifestPath: String?,
    cachePolicy: ScreenCachePolicy,
): String? =
    manifestPath?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (cachePolicy == ScreenCachePolicy.VERSION_GATED) {
            RemoteScreenManifestRepository.DEFAULT_MANIFEST_PATH
        } else {
            null
        }

private fun Module.registerOrchestrationBindings(
    navigationListener: (ActionOutcome.NavigationRequested) -> Unit,
    backListener: (ActionOutcome.BackRequested) -> Unit,
    clipboardListener: (ActionOutcome.ClipboardCopyRequested) -> Unit,
    customSlotRegistry: CustomSlotRegistry,
) {
    single<SnippetRegistry> { BuiltInSnippetModule.createDefaultRegistry() }
    single<CustomSlotRegistry> { customSlotRegistry }
    single<ActionDecoderRegistry> { BuiltInActionDecoders.createDefaultRegistry() }
    single<ActionRegistry> { BuiltInActionHandlers.createDefaultRegistry(apiExecutor = get()) }
    single<ActionDispatcher> { DefaultActionDispatcher(decoderRegistry = get(), actionRegistry = get()) }
    single {
        val sessionStore = get<SessionStore>()
        OfflineActionCoordinator(
            mutationQueue = get(),
            apiCallExecutor = get(),
            logger = get(),
            contextProvider = { ActionContext(sessionState = sessionStore.state.value) },
        )
    }
    factory {
        LayoutController(
            screenRepository = get(),
            actionDispatcher = get(),
            sessionStore = get(),
            analyticsTracker = get(),
            scope = get(),
            navigationListener = navigationListener,
            backListener = backListener,
            clipboardListener = clipboardListener,
            logger = get(),
            offlineCoordinator = get(),
            platformBridges = get(),
            sseTransport = get(),
        )
    }
}

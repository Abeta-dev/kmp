package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.actions.handler.ActionDispatcher
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.analytics.AnalyticsEvent
import dev.abeta.kmp.analytics.AnalyticsTracker
import dev.abeta.kmp.analytics.AnalyticsTrackingPayload
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.SnippetDeltaOp
import dev.abeta.kmp.contracts.SnippetDeltaPatch
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.contracts.TrackingContract
import dev.abeta.kmp.core.coroutines.DefaultDispatcherProvider
import dev.abeta.kmp.core.error.AppError
import dev.abeta.kmp.core.error.ValidationError
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.logging.NoOpAppLogger
import dev.abeta.kmp.core.platform.ConnectivityStatus
import dev.abeta.kmp.core.platform.DeepLinkParser
import dev.abeta.kmp.core.platform.HapticStyle
import dev.abeta.kmp.core.platform.PlatformCapabilities
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.layout.platform.PlatformBridgeBundle
import dev.abeta.kmp.layout.platform.toHapticStyle
import dev.abeta.kmp.layout.repository.ScreenRepository
import dev.abeta.kmp.network.sse.SseReconnectPolicy
import dev.abeta.kmp.network.sse.SseTransport
import dev.abeta.kmp.state.session.SessionStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/**
 * Stateful SDUI screen orchestrator coordinating [ScreenRepository], [ActionDispatcher],
 * [SessionStore], [AnalyticsTracker], optional [OfflineActionCoordinator], and host [PlatformBridgeBundle].
 */
@Suppress("LongParameterList", "TooManyFunctions", "LargeClass")
class LayoutController(
    private val screenRepository: ScreenRepository,
    private val actionDispatcher: ActionDispatcher,
    private val sessionStore: SessionStore,
    private val analyticsTracker: AnalyticsTracker,
    private val scope: CoroutineScope,
    private val navigationListener: (ActionOutcome.NavigationRequested) -> Unit = {},
    private val backListener: (ActionOutcome.BackRequested) -> Unit = {},
    private val clipboardListener: (ActionOutcome.ClipboardCopyRequested) -> Unit = {},
    private val logger: AppLogger = NoOpAppLogger(),
    private val offlineCoordinator: OfflineActionCoordinator? = null,
    private val platformBridges: PlatformBridgeBundle = PlatformBridgeBundle.createTestDefault(),
    private val sseTransport: SseTransport? = null,
    private val defaultDispatcher: CoroutineDispatcher = DefaultDispatcherProvider().default,
) {
    private val _uiState = MutableStateFlow<LayoutUiState>(LayoutUiState.Idle)

    /** Observable SDUI screen UI state. */
    val uiState: StateFlow<LayoutUiState> = _uiState.asStateFlow()

    /** Active host OS capability snapshot. */
    val capabilities: PlatformCapabilities
        get() = platformBridges.capabilities

    /** Most recently requested or loaded screen identifier, if any. */
    val currentScreenId: String?
        get() = loadTracker.activeScreenId

    private val loadTracker = ScreenLoadTracker()
    private val screenJobs = ScreenJobRegistry()
    private val trackedImpressions = BoundedImpressionSet()
    private val trackedNodeImpressions = BoundedImpressionSet()
    private val pendingDeepLinkParams = MutableStateFlow<Map<String, String>>(emptyMap())
    private val pendingRestoredFormValues = MutableStateFlow<Map<String, String>>(emptyMap())
    private val sensitiveFields = SensitiveFieldRegistry(sessionStore)

    private val currentGeneration: Long
        get() = loadTracker.currentGeneration

    private val streamController =
        LayoutStreamController(
            scope = scope,
            sseTransport = sseTransport,
            logger = logger,
            onPatch = ::applyDeltaPatch,
            onStreamingChanged = { streaming ->
                updateReady { current ->
                    if (current.isStreaming != streaming) current.copy(isStreaming = streaming) else current
                }
            },
        )
    private val bridgeOutcomeExecutor =
        PlatformBridgeOutcomeExecutor(
            bridges = platformBridges,
            navigationListener = navigationListener,
            clipboardListener = clipboardListener,
            showToast = { message, variant ->
                updateReady {
                    it.withToast(ActionOutcome.ToastRequested(message = message, variant = variant))
                }
            },
            dispatchFollowUp = { followUp -> dispatchAndApply(followUp, currentGeneration) },
        )

    /** Loads the SDUI screen identified by [screenId], returning the launched [Job]. */
    fun loadScreen(
        screenId: String,
        showLoader: Boolean = true,
    ): Job = loadScreenInternal(screenId = screenId, showLoader = showLoader, preserveJob = null)

    private fun loadScreenInternal(
        screenId: String,
        showLoader: Boolean,
        preserveJob: Job?,
    ): Job {
        val generation = loadTracker.beginLoad(screenId)
        screenJobs.cancelAll(skipJob = preserveJob)
        stopStream()
        trackedImpressions.clear()
        trackedNodeImpressions.clear()
        if (showLoader || _uiState.value !is LayoutUiState.Ready) {
            _uiState.value = LayoutUiState.Loading
        }
        val job =
            scope.launch {
                when (val result = screenRepository.fetchScreen(screenId)) {
                    is AppResult.Failure -> {
                        if (generation != currentGeneration) return@launch
                        logger.warn(TAG, "Failed to load screen '$screenId': ${result.error.message}")
                        handleLoadScreenFailure(
                            screenId = screenId,
                            error = result.error,
                            showLoader = showLoader,
                            generation = generation,
                        )
                    }

                    is AppResult.Success -> {
                        if (generation != currentGeneration) return@launch
                        onPageLoaded(result.value, generation)
                    }
                }
            }
        loadTracker.attachLoadJobOrCancel(job = job, generation = generation)
        return job
    }

    private fun handleLoadScreenFailure(
        screenId: String,
        error: AppError,
        showLoader: Boolean,
        generation: Long,
    ) {
        if (!showLoader && _uiState.value is LayoutUiState.Ready) {
            updateReadyIfGeneration(generation) { current ->
                current
                    .copy(isRefreshing = false)
                    .withToast(ActionOutcome.ToastRequested(message = error.message, variant = "error"))
            }
        } else if (generation == currentGeneration) {
            _uiState.value = LayoutUiState.Error(error = error, screenId = screenId)
        }
    }

    /** Retries loading the most recently requested screen, if any. */
    fun retry(): Job? = loadTracker.activeScreenId?.let { loadScreen(it, showLoader = true) }

    /** Parses a custom-scheme or HTTPS App/Universal link and navigates to its resolved screen. */
    fun handleDeepLink(uri: String): Job? {
        val parsed = DeepLinkParser.parse(uri) ?: return null
        pendingDeepLinkParams.value = parsed.params
        return loadScreen(parsed.screenId)
    }

    /**
     * Observes OS network reachability until cancelled, updating [LayoutUiState.Ready.isOffline]
     * and automatically flushing queued offline mutations upon connectivity recovery.
     */
    suspend fun observeConnectivity() {
        val monitor = platformBridges.connectivityMonitor
        ConnectivityMonitorLifecycle.acquire(monitor)
        var previouslyOffline = monitor.status.value == ConnectivityStatus.OFFLINE
        updateReady { it.copy(isOffline = previouslyOffline) }
        try {
            monitor.status.collect { status ->
                val nowOffline = status == ConnectivityStatus.OFFLINE
                updateReady { it.copy(isOffline = nowOffline) }
                if (previouslyOffline && !nowOffline) {
                    flushOfflineActions()
                }
                previouslyOffline = nowOffline
            }
        } finally {
            withContext(NonCancellable) {
                ConnectivityMonitorLifecycle.release(monitor)
            }
        }
    }

    /** Triggers the active page's `pull_to_refresh` action or performs a quiet screen reload. */
    fun refreshFromPull(): Job? {
        val ready = _uiState.value as? LayoutUiState.Ready
        val pullAction = ready?.page?.pullToRefresh
        val screenId = loadTracker.activeScreenId
        return when {
            ready == null || (pullAction == null && screenId == null) -> {
                null
            }

            pullAction == null -> {
                updateReady { it.copy(isRefreshing = true) }
                loadScreen(screenId = requireNotNull(screenId), showLoader = false)
            }

            else -> {
                launchAction(action = pullAction, isPullRefresh = true)
            }
        }
    }

    /** Dispatches the active page's cursor pagination `load_more_action`, if available. */
    fun loadMore(): Job? {
        val generation = currentGeneration
        var actionToDispatch: ActionRef? = null
        _uiState.update { current ->
            actionToDispatch = null
            val ready = current as? LayoutUiState.Ready
            val candidate =
                ready
                    ?.page
                    ?.pagination
                    ?.takeIf { it.hasMore && !ready.isLoadingMore }
                    ?.loadMoreAction
            if (ready != null && candidate != null) {
                actionToDispatch = candidate
                ready.copy(isLoadingMore = true)
            } else {
                current
            }
        }
        val action = actionToDispatch ?: return null
        return screenJobs.track(
            scope.launch {
                try {
                    dispatchAndApply(action, generation)
                } finally {
                    updateReadyIfGeneration(generation) { it.copy(isLoadingMore = false) }
                }
            },
        )
    }

    /** Flushes all queued offline API actions through [offlineCoordinator], if present. */
    fun flushOfflineActions(): Job? {
        val coordinator = offlineCoordinator ?: return null
        return scope.launch {
            val result =
                coordinator.flushAll(
                    onFollowUpAction = { followUp -> dispatchAndApply(followUp, currentGeneration) },
                )
            when (result) {
                is AppResult.Success -> {
                    val report = result.value
                    updateReady { current ->
                        LayoutStateReducer.applyOfflineFlushed(
                            current = current,
                            pendingCount = coordinator.status.value.pendingCount,
                            succeededCount = report.succeeded,
                        )
                    }
                }

                is AppResult.Failure -> {
                    logger.warn(TAG, "Failed to flush offline actions: ${result.error.message}")
                    updateReady { it.copy(pendingOfflineActions = coordinator.status.value.pendingCount) }
                }
            }
        }
    }

    /** Updates a form field value in [SessionStore] (sensitive fields stay in memory only) and clears its error. */
    fun onFormFieldChanged(
        fieldId: String,
        value: String,
    ) {
        sessionStore.put(fieldId, JsonPrimitive(value))
        updateReady { current ->
            current.copy(
                formValues = current.formValues + (fieldId to value),
                validationErrors = current.validationErrors - fieldId,
            )
        }
    }

    /** Returns active or pending restored form values for persistence, excluding sensitive fields. */
    fun currentFormValuesSnapshot(): Map<String, String> {
        val values = (_uiState.value as? LayoutUiState.Ready)?.formValues ?: pendingRestoredFormValues.value
        return sensitiveFields.withoutSensitive(values)
    }

    /**
     * Restores persisted form field values into [SessionStore] and active UI state (or queues
     * them for the next loaded page), supporting Android process-death recovery.
     */
    fun restoreFormValues(values: Map<String, String>) {
        if (values.isEmpty()) return
        values.forEach { (fieldId, value) ->
            sessionStore.put(fieldId, JsonPrimitive(value))
        }
        pendingRestoredFormValues.update { it + values }
        updateReady { current ->
            current.copy(formValues = current.formValues + values)
        }
    }

    /** Records a deduplicated impression for [snippet] when it becomes visible. */
    fun onSnippetImpression(snippet: SnippetEnvelope) {
        val tracking = snippet.tracking ?: return
        if (!trackedImpressions.record(snippet.snippetId)) {
            return
        }
        analyticsTracker.trackImpression(
            LayoutAnalyticsHelper.buildSnippetImpressionPayload(
                snippet = snippet,
                tracking = tracking,
                pageId = currentPageId(),
            ),
        )
    }

    /** Records a deduplicated impression for a composed node identified by [nodeKey]. */
    fun onNodeImpression(
        nodeKey: String,
        tracking: TrackingContract,
    ) {
        if (nodeKey.isBlank() || !trackedNodeImpressions.record(nodeKey)) {
            return
        }
        analyticsTracker.trackImpression(
            LayoutAnalyticsHelper.buildNodeImpressionPayload(
                nodeKey = nodeKey,
                tracking = tracking,
                pageId = currentPageId(),
            ),
        )
    }

    /** Dismisses the currently visible overlay dialog, if any. */
    fun dismissOverlay() {
        updateReady { current -> if (current.activeOverlay != null) current.copy(activeOverlay = null) else current }
    }

    /** Dismisses the currently visible toast message, if any. */
    fun dismissToast() {
        updateReady { current -> if (current.activeToast != null) current.copy(activeToast = null) else current }
    }

    /** Dismisses the currently active feedback overlay, if any. */
    fun dismissFeedback() {
        updateReady { current -> if (current.activeFeedback != null) current.copy(activeFeedback = null) else current }
    }

    /** Dispatches an [ActionRef] through [actionDispatcher] and applies resulting outcomes. */
    fun onAction(action: ActionRef): Job {
        val isPullRefresh = (_uiState.value as? LayoutUiState.Ready)?.page?.pullToRefresh == action
        return launchAction(action = action, isPullRefresh = isPullRefresh)
    }

    /** Applies an incremental [SnippetDeltaPatch] to the active [LayoutUiState.Ready] page. */
    fun applyDeltaPatch(patch: SnippetDeltaPatch) {
        val generation = currentGeneration
        var updatedPage: PageResponse? = null
        updateReady { current ->
            val patched = applySnippetDeltaPatch(current.page, patch)
            updatedPage = patched
            current.copy(page = patched)
        }
        val targetPage = updatedPage ?: return
        sensitiveFields.registerAfterPatch(patch.op, targetPage.snippets)
        val mayChangeCatalog =
            targetPage.floatingCart != null &&
                patch.op != SnippetDeltaOp.APPEND_TEXT &&
                patch.op != SnippetDeltaOp.UPDATE_PAGE_META
        if (mayChangeCatalog) {
            screenJobs.track(
                scope.launch(defaultDispatcher) {
                    val catalog = extractPrecomputedProductCatalog(targetPage)
                    updateReadyIfGeneration(generation) { current ->
                        if (current.page == targetPage) current.copy(cartProductCatalog = catalog) else current
                    }
                },
            )
        }
    }

    /** Connects to an SSE stream at [path] via [sseTransport] and applies incoming [SnippetDeltaPatch] frames. */
    fun observeStream(
        path: String,
        headers: Map<String, String> = emptyMap(),
        lastEventId: String? = null,
        reconnectPolicy: SseReconnectPolicy = SseReconnectPolicy(),
    ): Job? = streamController.observe(path, headers, lastEventId, reconnectPolicy)

    /** Cancels the currently active SSE stream, if any, and resets [LayoutUiState.Ready.isStreaming]. */
    fun stopStream() = streamController.stop()

    private fun launchAction(
        action: ActionRef,
        isPullRefresh: Boolean,
    ): Job {
        val generation = currentGeneration
        if (isPullRefresh) {
            updateReadyIfGeneration(generation) { it.copy(isRefreshing = true) }
        }
        val job =
            scope.launch {
                try {
                    dispatchAndApply(action, generation)
                    if (isPullRefresh) {
                        loadTracker.activeLoadJob?.takeIf { it.isActive }?.join()
                    }
                } finally {
                    if (isPullRefresh) {
                        updateReady { it.copy(isRefreshing = false) }
                    }
                }
            }
        return if (isPullRefresh) job else screenJobs.track(job)
    }

    private suspend fun dispatchAndApply(
        action: ActionRef,
        generation: Long,
    ) {
        if (generation != currentGeneration) return
        updateReadyIfGeneration(generation) { current ->
            if (current.validationErrors.isNotEmpty()) current.copy(validationErrors = emptyMap()) else current
        }
        LayoutAnalyticsHelper
            .buildActionInteractionEvents(action = action, pageId = currentPageId())
            .forEach(analyticsTracker::track)
        val context =
            LayoutStateReducer.buildActionContext(
                ready = _uiState.value as? LayoutUiState.Ready,
                sessionState = sessionStore.state.value,
            )
        val results = actionDispatcher.dispatch(action, context)
        if (generation != currentGeneration) return
        for (result in results) {
            applyDispatchResult(result, generation)
        }
        maybeEnqueueOfflineCalls(action, results, generation)
    }

    private suspend fun maybeEnqueueOfflineCalls(
        action: ActionRef,
        results: List<AppResult<ActionOutcome>>,
        generation: Long,
    ) {
        val coordinator = offlineCoordinator ?: return
        val summary =
            enqueueFailedOfflineCalls(
                coordinator = coordinator,
                action = action,
                results = results,
                httpServerErrorMin = HTTP_SERVER_ERROR_MIN,
            ) ?: return
        updateReadyIfGeneration(generation) { current ->
            LayoutStateReducer.applyOfflineEnqueued(current, summary.pendingCount, summary.hasCustomErrorAction)
        }
    }

    private suspend fun onPageLoaded(
        page: PageResponse,
        generation: Long,
    ) {
        if (generation != currentGeneration) return
        loadTracker.updateActiveScreenId(generation = generation, screenId = page.pageId)
        val deepLinkParams = pendingDeepLinkParams.getAndUpdate { emptyMap() }
        val restored = pendingRestoredFormValues.getAndUpdate { emptyMap() }
        val initialFormValues = sensitiveFields.seedPage(page.snippets, restored) + deepLinkParams
        val cartCatalog =
            if (page.floatingCart == null) {
                PrecomputedEmptyProductCatalog
            } else {
                withContext(defaultDispatcher) { extractPrecomputedProductCatalog(page) }
            }
        analyticsTracker.track(LayoutAnalyticsHelper.buildPageOpenEvent(page, deepLinkParams))
        page.tracking?.let { tracking ->
            analyticsTracker.trackImpression(
                AnalyticsTrackingPayload(
                    eventName = tracking.eventName,
                    properties = tracking.properties,
                ),
            )
        }
        if (generation != currentGeneration) return
        _uiState.value =
            LayoutUiState.Ready(
                page = page,
                formValues = initialFormValues,
                pendingOfflineActions = offlineCoordinator?.status?.value?.pendingCount ?: 0,
                isOffline = platformBridges.connectivityMonitor.status.value == ConnectivityStatus.OFFLINE,
                cartProductCatalog = cartCatalog,
            )
        dispatchPageActions(page, generation)
        if (generation == currentGeneration) {
            page.streamSpec?.let(streamController::observeFromSpec)
        }
    }

    private suspend fun dispatchPageActions(
        page: PageResponse,
        generation: Long,
    ) {
        if (page.pageActions.isEmpty()) return
        val context =
            LayoutStateReducer.buildActionContext(
                ready = _uiState.value as? LayoutUiState.Ready,
                sessionState = sessionStore.state.value,
            )
        for (pageAction in page.pageActions) {
            if (generation != currentGeneration) break
            val results = actionDispatcher.dispatch(pageAction, context)
            if (generation == currentGeneration) {
                for (result in results) {
                    applyDispatchResult(result, generation)
                }
            }
        }
    }

    private suspend fun applyDispatchResult(
        result: AppResult<ActionOutcome>,
        generation: Long,
    ) {
        when (result) {
            is AppResult.Failure -> applyFailure(result.error, generation)
            is AppResult.Success -> applyOutcome(result.value, generation)
        }
    }

    private fun applyFailure(
        error: AppError,
        generation: Long,
    ) {
        logger.warn(TAG, "Action dispatch failure (${error.code}): ${error.message}")
        if (error is ValidationError) {
            platformBridges.hapticEngine.perform(HapticStyle.ERROR)
        }
        updateReadyIfGeneration(generation) { current -> LayoutStateReducer.applyFailure(current, error) }
    }

    private suspend fun applyOutcome(
        outcome: ActionOutcome,
        generation: Long,
    ) {
        if (!bridgeOutcomeExecutor.executeIfBridgeOutcome(outcome)) {
            applyStandardOutcome(outcome, generation)
        }
    }

    private suspend fun applyStandardOutcome(
        outcome: ActionOutcome,
        generation: Long,
    ) {
        when (outcome) {
            ActionOutcome.Handled -> {
                // Already handled synchronously by the action handler.
            }

            is ActionOutcome.NavigationRequested -> {
                stopStream()
                navigationListener(outcome)
            }

            is ActionOutcome.BackRequested -> {
                stopStream()
                backListener(outcome)
            }

            is ActionOutcome.TrackingRequested -> {
                trackOutcome(outcome)
            }

            is ActionOutcome.StateMutated -> {
                applyStateMutation(outcome, generation)
            }

            is ActionOutcome.OverlayRequested -> {
                applyOverlayRequested(outcome, generation)
            }

            is ActionOutcome.OverlayDismissed -> {
                updateReadyIfGeneration(generation) { LayoutStateReducer.applyOverlayDismissed(it, outcome) }
            }

            is ActionOutcome.ToastRequested -> {
                updateReadyIfGeneration(generation) { it.withToast(outcome) }
            }

            is ActionOutcome.RefreshRequested -> {
                applyRefreshRequested(outcome)
            }

            is ActionOutcome.SnippetsUpdated -> {
                applySnippetsUpdated(outcome, generation)
            }

            is ActionOutcome.FeedbackTriggered -> {
                applyFeedbackTriggered(outcome, generation)
            }

            is ActionOutcome.ApiCallResult -> {
                updateReadyIfGeneration(generation) { LayoutStateReducer.applyApiCallFailure(it, outcome) }
            }

            else -> {
                // Platform bridge outcomes are handled by PlatformBridgeOutcomeExecutor.
            }
        }
    }

    private suspend fun applyOverlayRequested(
        outcome: ActionOutcome.OverlayRequested,
        generation: Long,
    ) {
        val initialSheetValues =
            if (outcome.snippets.isNotEmpty()) {
                sensitiveFields.registerAndSeed(outcome.snippets)
            } else {
                emptyMap()
            }
        updateReadyIfGeneration(generation) { current ->
            current.copy(
                activeOverlay = outcome,
                formValues = initialSheetValues + current.formValues,
            )
        }
        val remoteSheetId = outcome.sheetScreenId?.trim()?.takeIf { it.isNotEmpty() }
        if (remoteSheetId != null && outcome.snippets.isEmpty()) {
            val fetchedSnippets =
                fetchRemoteOverlaySnippets(screenRepository, remoteSheetId, logger, TAG) ?: return
            if (generation != currentGeneration) return
            val seeded = sensitiveFields.registerAndSeed(fetchedSnippets)
            updateReadyIfGeneration(generation) { current ->
                val active = current.activeOverlay
                if (active != null && active.dialogId == outcome.dialogId) {
                    current.copy(
                        activeOverlay = active.copy(snippets = fetchedSnippets),
                        formValues = seeded + current.formValues,
                    )
                } else {
                    current
                }
            }
        }
    }

    private fun currentPageId(): String? {
        val readyPageId = (_uiState.value as? LayoutUiState.Ready)?.page?.pageId
        return readyPageId ?: loadTracker.activeScreenId
    }

    private suspend fun applySnippetsUpdated(
        outcome: ActionOutcome.SnippetsUpdated,
        generation: Long,
    ) {
        var updatedPage: PageResponse? = null
        updateReadyIfGeneration(generation) { current ->
            val nextSnippets = SnippetListMutator.mutate(current.page.snippets, outcome)
            val nextPage = current.page.copy(snippets = nextSnippets)
            updatedPage = nextPage
            current.copy(page = nextPage)
        }
        val targetPage = updatedPage ?: return
        sensitiveFields.register(targetPage.snippets)
        if (targetPage.floatingCart != null) {
            val catalog = withContext(defaultDispatcher) { extractPrecomputedProductCatalog(targetPage) }
            updateReadyIfGeneration(generation) { current ->
                if (current.page == targetPage) current.copy(cartProductCatalog = catalog) else current
            }
        }
    }

    private fun applyFeedbackTriggered(
        outcome: ActionOutcome.FeedbackTriggered,
        generation: Long,
    ) {
        platformBridges.hapticEngine.perform(outcome.effect.toHapticStyle())
        updateReadyIfGeneration(generation) { current -> LayoutStateReducer.applyFeedback(current, outcome) }
    }

    private fun trackOutcome(outcome: ActionOutcome.TrackingRequested) {
        analyticsTracker.track(
            AnalyticsEvent(
                name = outcome.eventName,
                properties = LayoutStateReducer.toAnalyticsProperties(outcome.properties),
                screenName = currentPageId(),
            ),
        )
    }

    private fun applyStateMutation(
        outcome: ActionOutcome.StateMutated,
        generation: Long,
    ) {
        sessionStore.putAll(outcome.savedEntries)
        sessionStore.remove(outcome.deletedKeys)
        updateReadyIfGeneration(generation) { current -> LayoutStateReducer.applyStateMutation(current, outcome) }
    }

    private suspend fun applyRefreshRequested(outcome: ActionOutcome.RefreshRequested) {
        val targetPage = outcome.pageId ?: loadTracker.activeScreenId ?: return
        loadScreenInternal(
            screenId = targetPage,
            showLoader = outcome.showLoader,
            preserveJob = currentCoroutineContext()[Job],
        )
    }

    private inline fun updateReady(transform: (LayoutUiState.Ready) -> LayoutUiState.Ready) {
        _uiState.update { current ->
            if (current is LayoutUiState.Ready) transform(current) else current
        }
    }

    private inline fun updateReadyIfGeneration(
        generation: Long,
        transform: (LayoutUiState.Ready) -> LayoutUiState.Ready,
    ) {
        if (generation != currentGeneration) return
        _uiState.update { current ->
            if (current is LayoutUiState.Ready && generation == currentGeneration) transform(current) else current
        }
    }

    private companion object {
        const val TAG = "LayoutController"
        const val HTTP_SERVER_ERROR_MIN = 500
    }
}

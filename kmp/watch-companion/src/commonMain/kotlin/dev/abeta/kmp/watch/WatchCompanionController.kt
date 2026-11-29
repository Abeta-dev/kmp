package dev.abeta.kmp.watch

import dev.abeta.kmp.actions.handler.ActionDispatcher
import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.actions.model.ActionContext
import dev.abeta.kmp.analytics.AnalyticsEvent
import dev.abeta.kmp.analytics.AnalyticsTracker
import dev.abeta.kmp.analytics.LoggerAnalyticsTracker
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.FeedbackEffect
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.core.logging.NoOpAppLogger
import dev.abeta.kmp.core.platform.ConnectivityMonitor
import dev.abeta.kmp.core.platform.ConnectivityStatus
import dev.abeta.kmp.core.platform.ExternalLauncherPort
import dev.abeta.kmp.core.platform.HapticEngine
import dev.abeta.kmp.core.platform.HapticStyle
import dev.abeta.kmp.core.platform.MutableConnectivityMonitor
import dev.abeta.kmp.core.platform.NoOpHapticEngine
import dev.abeta.kmp.core.platform.RecordingExternalLauncherPort
import dev.abeta.kmp.core.platform.RecordingSharePort
import dev.abeta.kmp.core.platform.SharePort
import dev.abeta.kmp.core.platform.ShareRequest
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.state.session.InMemorySessionStore
import dev.abeta.kmp.state.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Headless companion state controller for watchOS WatchKit & Android Wear OS hosts.
 * Coordinates [WatchPageSource], [ActionDispatcher], [SessionStore], [HapticEngine], and OS bridges
 * without Compose UI or UIKit dependencies.
 */
@Suppress("LongParameterList", "TooManyFunctions")
class WatchCompanionController(
    private val pageSource: WatchPageSource,
    private val actionDispatcher: ActionDispatcher,
    private val scope: CoroutineScope,
    private val mapper: WatchScreenMapper = WatchScreenMapper(),
    private val sessionStore: SessionStore = InMemorySessionStore(),
    private val analyticsTracker: AnalyticsTracker = LoggerAnalyticsTracker(NoOpAppLogger()),
    private val hapticEngine: HapticEngine = NoOpHapticEngine,
    private val externalLauncher: ExternalLauncherPort = RecordingExternalLauncherPort(),
    private val sharePort: SharePort = RecordingSharePort(),
    private val connectivityMonitor: ConnectivityMonitor = MutableConnectivityMonitor(),
) {
    private val _uiState = MutableStateFlow<WatchUiState>(WatchUiState.Idle)

    /** Observable state stream rendered natively in WatchKit SwiftUI or Wear OS Compose Tiles. */
    val uiState: StateFlow<WatchUiState> = _uiState.asStateFlow()

    private val loadState = MutableStateFlow(LoadState())
    private val screenScopedJobs = MutableStateFlow<Set<Job>>(emptySet())

    /** Loads and maps the SDUI screen [screenId] for wearable presentation. */
    fun loadScreen(screenId: String = DEFAULT_WATCH_SCREEN): Job {
        val targetScreenId = screenId
        return loadScreenInternal(screenId = targetScreenId, preserveJob = null)
    }

    private fun loadScreenInternal(
        screenId: String,
        preserveJob: Job?,
    ): Job {
        val previousState =
            loadState.getAndUpdate { current ->
                LoadState(
                    activeScreenId = screenId,
                    generation = current.generation + 1L,
                    activeLoadJob = null,
                )
            }
        val generation = previousState.generation + 1L
        previousState.activeLoadJob?.cancel()
        cancelScreenScopedJobs(skipJob = preserveJob)
        updateUiStateIfGeneration(generation) { WatchUiState.Loading }
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                when (val result = pageSource.fetchPage(screenId)) {
                    is AppResult.Failure -> {
                        val updated =
                            updateUiStateIfGeneration(generation) {
                                WatchUiState.Error(error = result.error, screenId = screenId)
                            }
                        if (updated) {
                            hapticEngine.perform(HapticStyle.ERROR)
                        }
                    }

                    is AppResult.Success -> {
                        if (!isCurrentGeneration(generation)) return@launch
                        handleLoadedPage(result.value, generation)
                    }
                }
            }
        installLoadJob(generation = generation, job = job)
        return job
    }

    private fun installLoadJob(
        generation: Long,
        job: Job,
    ) {
        job.invokeOnCompletion {
            loadState.update { current ->
                if (current.activeLoadJob === job) current.copy(activeLoadJob = null) else current
            }
        }
        var installed = false
        loadState.update { current ->
            if (current.generation == generation) {
                installed = true
                current.copy(activeLoadJob = job)
            } else {
                installed = false
                current
            }
        }
        if (installed) {
            job.start()
        } else {
            job.cancel()
        }
    }

    /** Reloads the currently active watch screen. */
    fun refresh(): Job = loadScreen(loadState.value.activeScreenId)

    internal fun cancelActiveLoad() {
        val previous = loadState.getAndUpdate { current -> current.copy(activeLoadJob = null) }
        previous.activeLoadJob?.cancel()
    }

    /** Dispatches a user tap [action] on the watch and routes resulting haptics/outcomes. */
    fun onAction(action: ActionRef): Job {
        val snapshot = loadState.value
        val actionGeneration = snapshot.generation
        val screenId = snapshot.activeScreenId
        val job =
            scope.launch(start = CoroutineStart.LAZY) {
                if (!isCurrentGeneration(actionGeneration)) return@launch
                val context =
                    ActionContext(
                        sessionState = sessionStore.state.value,
                        metadata = mapOf("surface" to "watch", "page_id" to screenId),
                    )
                val results = actionDispatcher.dispatch(action, context)
                for (result in results) {
                    if (!isCurrentGeneration(actionGeneration)) break
                    applyDispatchResult(result, actionGeneration)
                }
            }
        trackScreenScopedJob(job)
        if (isCurrentGeneration(actionGeneration)) {
            job.start()
        } else {
            job.cancel()
        }
        return job
    }

    /** Clears transient toast and page feedback status on [WatchUiState.Ready]. */
    fun dismissToast() {
        updateReady {
            it.copy(
                activeToast = null,
                page = it.page.copy(lastFeedbackMessage = null),
            )
        }
    }

    /** Observes OS connectivity transitions until cancelled, updating [WatchGlancePage.isOffline]. */
    suspend fun observeConnectivity() {
        WatchConnectivityLifecycle.acquire(connectivityMonitor)
        try {
            updateReady { ready ->
                ready.copy(
                    page = ready.page.copy(isOffline = !connectivityMonitor.isOnline()),
                )
            }
            connectivityMonitor.status.collect { status ->
                val nowOffline = status == ConnectivityStatus.OFFLINE
                updateReady { ready -> ready.copy(page = ready.page.copy(isOffline = nowOffline)) }
            }
        } finally {
            withContext(NonCancellable) {
                WatchConnectivityLifecycle.release(connectivityMonitor)
            }
        }
    }

    private suspend fun handleLoadedPage(
        page: PageResponse,
        generation: Long,
    ) {
        if (!isCurrentGeneration(generation)) return
        val mapped = mapper.map(page = page, isOffline = !connectivityMonitor.isOnline())
        if (!updateUiStateIfGeneration(generation) { WatchUiState.Ready(page = mapped) }) return
        val context = ActionContext(sessionState = sessionStore.state.value)
        for (pageAction in page.pageActions) {
            if (!isCurrentGeneration(generation)) break
            val results = actionDispatcher.dispatch(pageAction, context)
            for (result in results) {
                if (!isCurrentGeneration(generation)) break
                applyDispatchResult(result, generation)
            }
        }
    }

    private suspend fun applyDispatchResult(
        result: AppResult<ActionOutcome>,
        generation: Long,
    ) {
        if (!isCurrentGeneration(generation)) return
        when (result) {
            is AppResult.Failure -> {
                triggerHapticIfGeneration(HapticStyle.ERROR, generation)
                updateReadyIfGeneration(generation) { it.copy(activeToast = result.error.message) }
            }

            is AppResult.Success -> {
                applyOutcome(result.value, generation)
            }
        }
    }

    private suspend fun applyOutcome(
        outcome: ActionOutcome,
        generation: Long,
    ) {
        if (!isCurrentGeneration(generation)) return
        if (!applyFeedbackOrBridgeOutcome(outcome, generation)) {
            applyNavigationOrStateOutcome(outcome, generation)
        }
    }

    private suspend fun applyFeedbackOrBridgeOutcome(
        outcome: ActionOutcome,
        generation: Long,
    ): Boolean =
        when (outcome) {
            is ActionOutcome.FeedbackTriggered -> {
                triggerHapticIfGeneration(outcome.effect.toHapticStyle(), generation)
                val toast = outcome.title ?: outcome.subtitle
                if (toast != null) updateReadyIfGeneration(generation) { it.copy(activeToast = toast) }
                true
            }

            is ActionOutcome.OpenUrlRequested -> {
                handleOpenUrl(outcome, generation)
                true
            }

            is ActionOutcome.ShareRequested -> {
                val res = sharePort.share(ShareRequest(text = outcome.text, title = outcome.title, url = outcome.url))
                if (isCurrentGeneration(generation) && res is AppResult.Failure) {
                    triggerHapticIfGeneration(HapticStyle.ERROR, generation)
                    updateReadyIfGeneration(generation) { it.copy(activeToast = res.error.message) }
                }
                true
            }

            is ActionOutcome.ApiCallResult -> {
                handleApiCallResult(outcome, generation)
                true
            }

            else -> {
                false
            }
        }

    private suspend fun handleOpenUrl(
        outcome: ActionOutcome.OpenUrlRequested,
        generation: Long,
    ) {
        val result = externalLauncher.openUrl(outcome.url)
        if (!isCurrentGeneration(generation)) return
        if (result is AppResult.Failure) {
            val fallback =
                outcome.fallbackRoute
                    ?.trim()
                    ?.removePrefix("/screens/")
                    ?.removePrefix("/")
                    ?.takeIf { it.isNotEmpty() }
            if (fallback != null) {
                loadScreenInternal(screenId = fallback, preserveJob = currentCoroutineContext()[Job])
            } else {
                triggerHapticIfGeneration(HapticStyle.ERROR, generation)
                updateReadyIfGeneration(generation) { it.copy(activeToast = result.error.message) }
            }
        }
    }

    private fun handleApiCallResult(
        outcome: ActionOutcome.ApiCallResult,
        generation: Long,
    ) {
        if (!isCurrentGeneration(generation)) return
        triggerHapticIfGeneration(if (outcome.isSuccess) HapticStyle.SUCCESS else HapticStyle.ERROR, generation)
        if (!outcome.isSuccess && outcome.followUpActions.isEmpty()) {
            val errorToast =
                outcome.errorMessage?.takeIf { it.isNotBlank() }
                    ?: "Request failed (${outcome.endpoint})"
            updateReadyIfGeneration(generation) { it.copy(activeToast = errorToast) }
        }
    }

    private suspend fun applyNavigationOrStateOutcome(
        outcome: ActionOutcome,
        generation: Long,
    ) {
        if (!isCurrentGeneration(generation)) return
        when (outcome) {
            is ActionOutcome.NavigationRequested -> {
                val nextId =
                    outcome.route
                        .trim()
                        .removePrefix("/screens/")
                        .removePrefix("/")
                if (nextId.isNotEmpty() && isCurrentGeneration(generation)) {
                    loadScreenInternal(screenId = nextId, preserveJob = currentCoroutineContext()[Job])
                }
            }

            is ActionOutcome.ToastRequested -> {
                updateReadyIfGeneration(generation) { it.copy(activeToast = outcome.message) }
            }

            is ActionOutcome.StateMutated -> {
                sessionStore.putAll(outcome.savedEntries)
                sessionStore.remove(outcome.deletedKeys)
            }

            is ActionOutcome.TrackingRequested -> {
                analyticsTracker.track(
                    AnalyticsEvent(
                        name = outcome.eventName,
                        properties = outcome.properties.mapValues { (_, v) -> v.toString() },
                    ),
                )
            }

            is ActionOutcome.RefreshRequested -> {
                val targetScreen = outcome.pageId ?: loadState.value.activeScreenId
                if (isCurrentGeneration(generation)) {
                    loadScreenInternal(screenId = targetScreen, preserveJob = currentCoroutineContext()[Job])
                }
            }

            else -> {}
        }
    }

    private fun trackScreenScopedJob(job: Job) {
        screenScopedJobs.update { it + job }
        job.invokeOnCompletion { screenScopedJobs.update { current -> current - job } }
    }

    private fun cancelScreenScopedJobs(skipJob: Job? = null) {
        screenScopedJobs.value.forEach { job ->
            if (job !== skipJob) {
                job.cancel()
            }
        }
    }

    private fun isCurrentGeneration(generation: Long): Boolean = loadState.value.generation == generation

    private fun triggerHapticIfGeneration(
        style: HapticStyle,
        generation: Long,
    ) {
        if (!isCurrentGeneration(generation)) return
        hapticEngine.perform(style)
        updateReadyIfGeneration(generation) { it.copy(lastHaptic = style) }
    }

    private inline fun updateUiStateIfGeneration(
        generation: Long,
        transform: (WatchUiState) -> WatchUiState,
    ): Boolean {
        var updated = false
        _uiState.update { current ->
            if (isCurrentGeneration(generation)) {
                updated = true
                transform(current)
            } else {
                updated = false
                current
            }
        }
        return updated
    }

    private inline fun updateReady(transform: (WatchUiState.Ready) -> WatchUiState.Ready) {
        _uiState.update { current -> if (current is WatchUiState.Ready) transform(current) else current }
    }

    private inline fun updateReadyIfGeneration(
        generation: Long,
        transform: (WatchUiState.Ready) -> WatchUiState.Ready,
    ) {
        if (!isCurrentGeneration(generation)) return
        _uiState.update { current ->
            if (current is WatchUiState.Ready && isCurrentGeneration(generation)) transform(current) else current
        }
    }

    private data class LoadState(
        val activeScreenId: String = DEFAULT_WATCH_SCREEN,
        val generation: Long = 0L,
        val activeLoadJob: Job? = null,
    )

    private companion object {
        const val DEFAULT_WATCH_SCREEN = "watch-status"

        fun FeedbackEffect.toHapticStyle(): HapticStyle =
            when (this) {
                FeedbackEffect.CELEBRATION -> HapticStyle.SUCCESS
                FeedbackEffect.CART_BOUNCE -> HapticStyle.CLICK
                FeedbackEffect.SHAKE_ERROR -> HapticStyle.ERROR
                FeedbackEffect.HAPTIC_TICK -> HapticStyle.TICK
            }
    }
}

private object WatchConnectivityLifecycle {
    private val mutex = Mutex()
    private val activeObservers = mutableMapOf<ConnectivityMonitor, Int>()

    suspend fun acquire(monitor: ConnectivityMonitor) {
        mutex.withLock {
            val current = activeObservers[monitor] ?: 0
            if (current == 0) {
                activeObservers[monitor] = 1
                var started = false
                try {
                    monitor.start()
                    started = true
                } finally {
                    if (!started) {
                        activeObservers.remove(monitor)
                    }
                }
            } else {
                activeObservers[monitor] = current + 1
            }
        }
    }

    suspend fun release(monitor: ConnectivityMonitor) {
        mutex.withLock {
            val current = activeObservers[monitor] ?: 0
            if (current <= 1) {
                activeObservers.remove(monitor)
                if (current == 1) {
                    monitor.stop()
                }
            } else {
                activeObservers[monitor] = current - 1
            }
        }
    }
}

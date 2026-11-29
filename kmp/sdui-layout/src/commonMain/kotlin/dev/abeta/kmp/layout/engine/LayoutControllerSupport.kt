package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.contracts.ActionRef
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.layout.repository.ScreenRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

private const val DEFAULT_MAX_TRACKED_IMPRESSIONS = 4_096

/**
 * Atomic state tracker coordinating monotonically increasing screen generations, the active
 * screen load [Job], and the most recently loaded screen identifier.
 */
internal class ScreenLoadTracker {
    private data class State(
        val generation: Long = 0L,
        val activeLoadJob: Job? = null,
        val activeScreenId: String? = null,
    )

    private val state = MutableStateFlow(State())

    val currentGeneration: Long
        get() = state.value.generation

    val activeScreenId: String?
        get() = state.value.activeScreenId

    val activeLoadJob: Job?
        get() = state.value.activeLoadJob

    fun beginLoad(screenId: String): Long {
        var previousJob: Job? = null
        val nextGeneration =
            state
                .updateAndGet { prev ->
                    previousJob = prev.activeLoadJob
                    State(
                        generation = prev.generation + 1L,
                        activeLoadJob = null,
                        activeScreenId = screenId,
                    )
                }.generation
        previousJob?.cancel()
        return nextGeneration
    }

    fun attachLoadJobOrCancel(
        job: Job,
        generation: Long,
    ) {
        var shouldCancel = false
        state.update { current ->
            when {
                current.generation != generation -> {
                    shouldCancel = true
                    current
                }

                job.isActive -> {
                    shouldCancel = false
                    current.copy(activeLoadJob = job)
                }

                else -> {
                    shouldCancel = false
                    current
                }
            }
        }
        if (shouldCancel) {
            job.cancel()
        }
    }

    fun updateActiveScreenId(
        generation: Long,
        screenId: String,
    ) {
        state.update { current ->
            if (current.generation == generation) current.copy(activeScreenId = screenId) else current
        }
    }
}

/**
 * Lock-free registry tracking screen-scoped coroutines so navigating away cancels in-flight work.
 */
internal class ScreenJobRegistry {
    private val jobs = MutableStateFlow<Set<Job>>(emptySet())

    fun track(job: Job): Job {
        jobs.update { it + job }
        job.invokeOnCompletion { jobs.update { current -> current - job } }
        return job
    }

    fun cancelAll(skipJob: Job? = null) {
        jobs.value.forEach { job ->
            if (job !== skipJob) {
                job.cancel()
            }
        }
    }
}

/**
 * Lock-free bounded FIFO set backed by [MutableStateFlow] for thread-safe deduplication of
 * snippet and composed-node impressions without unbounded memory growth.
 */
internal class BoundedImpressionSet(
    private val maxEntries: Int = DEFAULT_MAX_TRACKED_IMPRESSIONS,
) {
    private val keys = MutableStateFlow<Set<String>>(emptySet())

    fun clear() {
        keys.value = emptySet()
    }

    fun record(key: String): Boolean {
        var added = false
        keys.update { current ->
            if (key in current) {
                added = false
                current
            } else {
                added = true
                val next = LinkedHashSet<String>(minOf(current.size + 1, maxEntries))
                val iter = current.iterator()
                if (current.size >= maxEntries && iter.hasNext()) {
                    iter.next()
                }
                while (iter.hasNext()) {
                    next.add(iter.next())
                }
                next.add(key)
                next
            }
        }
        return added
    }
}

internal data class OfflineEnqueueSummary(
    val pendingCount: Int,
    val hasCustomErrorAction: Boolean,
)

internal suspend fun enqueueFailedOfflineCalls(
    coordinator: OfflineActionCoordinator,
    action: ActionRef,
    results: List<AppResult<ActionOutcome>>,
    httpServerErrorMin: Int,
): OfflineEnqueueSummary? {
    val transientFailures =
        results
            .filterIsInstance<AppResult.Failure>()
            .filter { LayoutStateReducer.isOfflineOrTransientNetworkError(it.error, httpServerErrorMin) }
    val failedPayloads =
        if (transientFailures.isEmpty()) {
            emptyList()
        } else {
            OfflinePayloadSelector.selectFailedNonGetCallApiPayloads(
                action = action,
                results = results,
                transientFailureCount = transientFailures.size,
            )
        }
    if (failedPayloads.isEmpty()) return null

    val primaryReason = transientFailures.first().error.message
    failedPayloads.forEach { payload ->
        coordinator.enqueueOfflineCall(payload = payload, reason = primaryReason)
    }
    return OfflineEnqueueSummary(
        pendingCount = coordinator.status.value.pendingCount,
        hasCustomErrorAction = failedPayloads.any { it.onError != null },
    )
}

internal suspend fun fetchRemoteOverlaySnippets(
    screenRepository: ScreenRepository,
    remoteSheetId: String,
    logger: AppLogger,
    tag: String,
): List<SnippetEnvelope>? =
    when (val result = screenRepository.fetchScreen(remoteSheetId)) {
        is AppResult.Success -> {
            result.value.snippets
        }

        is AppResult.Failure -> {
            logger.warn(tag, "Failed to load sheet screen '$remoteSheetId': ${result.error.message}")
            null
        }
    }

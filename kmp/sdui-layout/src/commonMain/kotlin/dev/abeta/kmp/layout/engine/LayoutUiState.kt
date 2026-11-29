package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.actions.handler.ActionOutcome
import dev.abeta.kmp.contracts.PageResponse
import dev.abeta.kmp.contracts.ProductCardSnippetData
import dev.abeta.kmp.core.error.AppError

/**
 * Immutable UI state emitted by [LayoutController] for rendering an SDUI screen.
 */
sealed interface LayoutUiState {
    /** Initial state before any screen load has been triggered. */
    data object Idle : LayoutUiState

    /** Screen fetch in progress. */
    data object Loading : LayoutUiState

    /** Active screen loaded and ready for interaction. */
    data class Ready(
        val page: PageResponse,
        val formValues: Map<String, String> = emptyMap(),
        val activeOverlay: ActionOutcome.OverlayRequested? = null,
        val activeToast: ActionOutcome.ToastRequested? = null,
        val validationErrors: Map<String, String> = emptyMap(),
        val isRefreshing: Boolean = false,
        val isLoadingMore: Boolean = false,
        val pendingOfflineActions: Int = 0,
        val activeFeedback: ActionOutcome.FeedbackTriggered? = null,
        val feedbackSequence: Long = 0L,
        val isOffline: Boolean = false,
        val errorShakeSequence: Long = 0L,
        val errorShakeTargetId: String? = null,
        val isStreaming: Boolean = false,
        val toastSequence: Long = 0L,
        val cartProductCatalog: List<ProductCardSnippetData> = emptyList(),
    ) : LayoutUiState

    /** Screen fetch failed with a typed [AppError]. */
    data class Error(
        val error: AppError,
        val screenId: String? = null,
    ) : LayoutUiState
}

internal fun LayoutUiState.Ready.withToast(toast: ActionOutcome.ToastRequested): LayoutUiState.Ready =
    copy(
        activeToast = toast,
        toastSequence = toastSequence + 1L,
    )

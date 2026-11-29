@file:Suppress("MatchingDeclarationName")

package dev.abeta.kmp.layout.ios

import androidx.compose.ui.window.ComposeUIViewController
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.logging.KermitAppLogger
import dev.abeta.kmp.layout.ui.SduiHandleHostedRoot
import dev.abeta.kmp.layout.ui.SduiHostedRoot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import platform.UIKit.UIViewController

/**
 * Lifecycle-aware handle wrapping an embedded iOS / iPadOS Compose [UIViewController] so SwiftUI
 * hosts can navigate between SDUI screens, dispatch deep links, and tear down resources without
 * recreating the Metal/Skiko surface or Koin graph.
 */
class SduiViewControllerHandle internal constructor(
    val viewController: UIViewController,
    private val onNavigate: (String) -> Unit,
    private val onDeepLink: (String) -> Unit,
    private val onClose: () -> Unit,
) {
    /** Navigates the mounted SDUI host to [screenId] in place without recreating [viewController]. */
    fun navigate(screenId: String) = onNavigate(screenId)

    /** Dispatches a full custom-scheme or Universal Link [uri] to the mounted SDUI controller. */
    fun handleDeepLink(uri: String) = onDeepLink(uri)

    /** Closes the underlying Koin graph and associated resources idempotently. */
    fun close() = onClose()
}

/**
 * Creates a reusable [SduiViewControllerHandle] backed by reactive navigation & deep-link flows
 * so SwiftUI `UIViewControllerRepresentable` wrappers can update routes without tearing down the
 * underlying Compose Metal surface or Koin container.
 */
fun createSduiViewControllerHandle(
    bffBaseUrl: String? = null,
    initialScreenId: String = "home",
    initialDarkTheme: Boolean = false,
): SduiViewControllerHandle {
    val sanitizedInitial = initialScreenId.trim().ifEmpty { "home" }
    val screenFlow = MutableStateFlow(sanitizedInitial)
    val deepLinkFlow = MutableStateFlow<Pair<Long, String>?>(null)
    val closeRef = MutableStateFlow<(() -> Unit)?>(null)
    val closed = MutableStateFlow(false)
    val logger = KermitAppLogger()

    val controller =
        ComposeUIViewController {
            SduiHandleHostedRoot(
                screenFlow = screenFlow,
                deepLinkFlow = deepLinkFlow,
                bffBaseUrl = bffBaseUrl,
                logger = logger,
                platformLabel = "iOS",
                initialDarkTheme = initialDarkTheme,
                onCloseReady = { closeFn ->
                    if (closed.value) {
                        closeFn()
                    } else {
                        closeRef.value = closeFn
                    }
                },
            )
        }

    return SduiViewControllerHandle(
        viewController = controller,
        onNavigate = { screenId ->
            val target = screenId.trim().ifEmpty { "home" }
            deepLinkFlow.value = null
            screenFlow.value = target
        },
        onDeepLink = { uri ->
            val trimmed = uri.trim()
            if (trimmed.isNotEmpty()) {
                deepLinkFlow.update { previous -> ((previous?.first ?: 0L) + 1L) to trimmed }
            }
        },
        onClose = {
            closed.value = true
            closeRef.getAndUpdate { null }?.invoke()
        },
    )
}

/**
 * Swift-friendly 2-parameter overload creating a self-contained iOS / iPadOS [UIViewController]
 * hosting [dev.abeta.kmp.layout.ui.SduiScreen] with a default [KermitAppLogger].
 */
fun createSduiViewController(
    screenId: String,
    bffBaseUrl: String?,
): UIViewController =
    createSduiViewController(
        screenId = screenId,
        bffBaseUrl = bffBaseUrl,
        logger = KermitAppLogger(),
    )

/**
 * Creates a self-contained iOS / iPadOS [UIViewController] hosting [dev.abeta.kmp.layout.ui.SduiScreen]
 * themed with [dev.abeta.kmp.tokens.DesignTheme] and wired via an isolated Koin application.
 */
fun createSduiViewController(
    screenId: String = "home",
    bffBaseUrl: String? = null,
    logger: AppLogger = KermitAppLogger(),
): UIViewController =
    ComposeUIViewController {
        SduiHostedRoot(
            screenId = screenId,
            bffBaseUrl = bffBaseUrl,
            logger = logger,
            platformLabel = "iOS",
        )
    }

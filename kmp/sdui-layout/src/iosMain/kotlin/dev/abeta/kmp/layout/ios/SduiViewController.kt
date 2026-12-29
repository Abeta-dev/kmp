@file:Suppress("MatchingDeclarationName")

package dev.abeta.kmp.layout.ios

import androidx.compose.ui.window.ComposeUIViewController
import dev.abeta.kmp.core.coroutines.ioDispatcher
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.logging.KermitAppLogger
import dev.abeta.kmp.layout.ui.HostedNetworkOptions
import dev.abeta.kmp.layout.ui.SduiHandleHostedRoot
import dev.abeta.kmp.layout.ui.SduiHostedRoot
import dev.abeta.kmp.layout.ui.resolveHostedBaseUrl
import dev.abeta.kmp.network.ports.AuthTokenProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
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
 * Swift-friendly [AuthTokenProvider] adapter: Swift cannot implement Kotlin `suspend` functions, so
 * hosts pass plain closures returning the current (or refreshed) bearer token, e.g. read from Keychain.
 */
private class ClosureAuthTokenProvider(
    private val accessTokenSource: () -> String?,
    private val refreshTokenSource: (() -> String?)?,
) : AuthTokenProvider {
    override suspend fun accessToken(): String? = withContext(ioDispatcher) { accessTokenSource() }

    override suspend fun refreshToken(): String? {
        val refresh = refreshTokenSource ?: return null
        return withContext(ioDispatcher) { refresh() }
    }
}

private fun hostedNetworkOptions(
    accessTokenProvider: (() -> String?)?,
    refreshTokenProvider: (() -> String?)?,
    extraHeaders: Map<String, String>,
    certificatePins: Map<String, List<String>>,
): HostedNetworkOptions =
    HostedNetworkOptions(
        authTokenProvider = accessTokenProvider?.let { ClosureAuthTokenProvider(it, refreshTokenProvider) },
        extraHeaders = extraHeaders,
        certificatePins = certificatePins,
    )

/**
 * Creates a reusable [SduiViewControllerHandle] backed by reactive navigation & deep-link flows
 * so SwiftUI `UIViewControllerRepresentable` wrappers can update routes without tearing down the
 * underlying Compose Metal surface or Koin container.
 *
 * [bffBaseUrl] is required unless [offlinePreview] is `true` (bundled offline demo screens).
 * [accessTokenProvider] / [refreshTokenProvider] supply bearer tokens for same-origin BFF requests,
 * [extraHeaders] adds static same-origin headers, and [certificatePins] maps hostnames to
 * `sha256/...` SPKI pins enforced by the Darwin `NSURLSession` engine.
 *
 * @throws IllegalArgumentException when [bffBaseUrl] is blank and [offlinePreview] is `false`.
 */
@Suppress("LongParameterList")
fun createSduiViewControllerHandle(
    bffBaseUrl: String? = null,
    initialScreenId: String = "home",
    initialDarkTheme: Boolean = false,
    offlinePreview: Boolean = false,
    accessTokenProvider: (() -> String?)? = null,
    refreshTokenProvider: (() -> String?)? = null,
    extraHeaders: Map<String, String> = emptyMap(),
    certificatePins: Map<String, List<String>> = emptyMap(),
): SduiViewControllerHandle {
    val resolvedBaseUrl = resolveHostedBaseUrl(bffBaseUrl, offlinePreview)
    val sanitizedInitial = initialScreenId.trim().ifEmpty { "home" }
    val screenFlow = MutableStateFlow(sanitizedInitial)
    val deepLinkFlow = MutableStateFlow<Pair<Long, String>?>(null)
    val closeRef = MutableStateFlow<(() -> Unit)?>(null)
    val closed = MutableStateFlow(false)
    val logger = KermitAppLogger()
    val networkOptions =
        hostedNetworkOptions(accessTokenProvider, refreshTokenProvider, extraHeaders, certificatePins)

    val controller =
        ComposeUIViewController {
            SduiHandleHostedRoot(
                screenFlow = screenFlow,
                deepLinkFlow = deepLinkFlow,
                bffBaseUrl = resolvedBaseUrl,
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
                networkOptions = networkOptions,
                offlinePreview = offlinePreview,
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
 *
 * [bffBaseUrl] must be non-blank; use [createSduiViewControllerHandle] with `offlinePreview = true`
 * for the bundled offline demo screens.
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
 *
 * [bffBaseUrl] must be non-blank unless [offlinePreview] is `true`; prefer [createSduiViewControllerHandle]
 * for in-place navigation, auth headers, and SPKI certificate pinning.
 *
 * @throws IllegalArgumentException when [bffBaseUrl] is blank and [offlinePreview] is `false`.
 */
fun createSduiViewController(
    screenId: String = "home",
    bffBaseUrl: String?,
    logger: AppLogger = KermitAppLogger(),
    offlinePreview: Boolean = false,
): UIViewController {
    val resolvedBaseUrl = resolveHostedBaseUrl(bffBaseUrl, offlinePreview)
    return ComposeUIViewController {
        SduiHostedRoot(
            screenId = screenId,
            bffBaseUrl = resolvedBaseUrl,
            logger = logger,
            platformLabel = "iOS",
            offlinePreview = offlinePreview,
        )
    }
}

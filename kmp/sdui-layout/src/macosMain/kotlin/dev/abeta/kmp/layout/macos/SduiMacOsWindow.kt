package dev.abeta.kmp.layout.macos

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import dev.abeta.kmp.core.logging.AppLogger
import dev.abeta.kmp.core.logging.KermitAppLogger
import dev.abeta.kmp.layout.snippet.CustomSlotRegistry
import dev.abeta.kmp.layout.ui.SduiHostedRoot
import dev.abeta.kmp.layout.ui.resolveHostedBaseUrl
import dev.abeta.kmp.network.ports.AuthTokenProvider

private const val DEFAULT_WINDOW_WIDTH_DP = 1040
private const val DEFAULT_WINDOW_HEIGHT_DP = 820

/**
 * Opens a native Cocoa macOS [Window] hosting [dev.abeta.kmp.layout.ui.SduiScreen] powered by
 * Koin orchestration and macOS [dev.abeta.kmp.layout.platform.PlatformBridgeBundle].
 *
 * [bffBaseUrl] is required unless [offlinePreview] is `true`; [authTokenProvider], [extraHeaders], and
 * [certificatePins] configure the BFF HTTP client exactly as on [SduiHostedRoot].
 */
@Suppress("LongParameterList")
fun launchMacOsSduiWindow(
    screenId: String = "home",
    bffBaseUrl: String? = null,
    title: String = "Abeta SDUI (macOS Native)",
    widthDp: Int = DEFAULT_WINDOW_WIDTH_DP,
    heightDp: Int = DEFAULT_WINDOW_HEIGHT_DP,
    logger: AppLogger = KermitAppLogger(),
    customSlotRegistry: CustomSlotRegistry = CustomSlotRegistry.Empty,
    authTokenProvider: AuthTokenProvider? = null,
    extraHeaders: Map<String, String> = emptyMap(),
    certificatePins: Map<String, List<String>> = emptyMap(),
    offlinePreview: Boolean = false,
) {
    val resolvedBaseUrl = resolveHostedBaseUrl(bffBaseUrl, offlinePreview)
    Window(
        title = title,
        size = DpSize(width = widthDp.dp, height = heightDp.dp),
    ) {
        SduiHostedRoot(
            screenId = screenId,
            bffBaseUrl = resolvedBaseUrl,
            logger = logger,
            platformLabel = "macOS",
            customSlotRegistry = customSlotRegistry,
            authTokenProvider = authTokenProvider,
            extraHeaders = extraHeaders,
            certificatePins = certificatePins,
            offlinePreview = offlinePreview,
        )
    }
}

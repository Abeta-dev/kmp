package dev.abeta.kmp.push

import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.network.sse.SseReconnectPolicy
import kotlinx.coroutines.flow.collect

actual fun platformPushRuntimeInfo(): PlatformPushRuntimeInfo =
    PlatformPushRuntimeInfo(
        platform = PushPlatformType.DESKTOP,
        defaultTransport = PushTransportType.WEB_VAPID,
        supportsNativePush = false,
        prefersSseInboxStream = true,
    )

/**
 * Desktop / JVM live notification bridge streaming `GET /api/v1/notifications/stream` into
 * [PushCoordinator] and invoking [onOsAlert] for incoming alerts.
 */
class DesktopNotificationStreamBridge(
    private val gateway: PushGateway,
    private val coordinator: PushCoordinator,
) {
    /**
     * Collects live SSE notifications until the calling coroutine is cancelled cleanly.
     */
    suspend fun streamIntoInbox(
        lastEventId: String? = null,
        reconnectPolicy: SseReconnectPolicy = SseReconnectPolicy(),
        onOsAlert: (NotificationInboxItem) -> Unit = {},
    ) {
        gateway.streamInbox(lastEventId = lastEventId, reconnectPolicy = reconnectPolicy).collect { result ->
            if (result is AppResult.Success) {
                coordinator.applyIncomingNotification(result.value)
                onOsAlert(result.value)
            }
        }
    }
}

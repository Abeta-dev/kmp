package dev.abeta.kmp.push

import dev.abeta.kmp.core.error.ForbiddenError
import dev.abeta.kmp.core.platform.DeepLinkTarget
import dev.abeta.kmp.core.platform.OsPermission
import dev.abeta.kmp.core.platform.PermissionPort
import dev.abeta.kmp.core.platform.PermissionStatus
import dev.abeta.kmp.core.platform.PushNotificationPort
import dev.abeta.kmp.core.result.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val DEFAULT_INBOX_LIMIT = 50

/**
 * Push registration lifecycle state machine mirrored across Web (`@abeta.dev/push`) and Native KMP.
 */
enum class PushRegistrationStatus {
    IDLE,
    CHECKING,
    PROMPT_READY,
    SUBSCRIBING,
    SUBSCRIBED,
    DENIED,
    UNSUPPORTED,
    ERROR,
}

/**
 * Device metadata attached when registering a push token with `PUT /api/v1/push/devices`.
 */
data class PushDeviceMetadata(
    val deviceId: String,
    val transport: PushTransportType = platformPushRuntimeInfo().defaultTransport,
    val platform: PushPlatformType = platformPushRuntimeInfo().platform,
    val locale: String = "en-IN",
    val timezone: String = "UTC",
    val appVersion: String = "",
)

/**
 * Observable push registration and preferences state exposed by [PushCoordinator].
 */
data class PushCoordinatorState(
    val status: PushRegistrationStatus = PushRegistrationStatus.IDLE,
    val permissionStatus: PermissionStatus = PermissionStatus.UNSUPPORTED,
    val config: PushConfig? = null,
    val activeDevice: PushDeviceRecord? = null,
    val preferences: PushPreferences? = null,
    val errorMessage: String? = null,
) {
    val isSubscribed: Boolean
        get() = status == PushRegistrationStatus.SUBSCRIBED && activeDevice?.active == true
}

/**
 * Observable durable notification inbox state exposed by [PushCoordinator].
 */
data class NotificationInboxState(
    val items: List<NotificationInboxItem> = emptyList(),
    val unreadCount: Int = 0,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Multiplatform coordinator orchestrating OS notification permissions, native push token registration,
 * token rotation, shared-device logout revocation, preferences, and durable inbox synchronization.
 */
class PushCoordinator(
    private val gateway: PushGateway,
    private val pushPort: PushNotificationPort,
    private val permissionPort: PermissionPort,
) {
    private val opMutex = Mutex()

    private val _state = MutableStateFlow(PushCoordinatorState())
    val state: StateFlow<PushCoordinatorState> = _state.asStateFlow()

    private val _inbox = MutableStateFlow(NotificationInboxState())
    val inbox: StateFlow<NotificationInboxState> = _inbox.asStateFlow()

    /**
     * Checks OS notification permission status and loads remote config, user preferences, and initial inbox items.
     */
    suspend fun bootstrap(): AppResult<PushCoordinatorState> =
        opMutex.withLock {
            _state.update { it.copy(status = PushRegistrationStatus.CHECKING, errorMessage = null) }
            val perm = permissionPort.checkStatus(OsPermission.NOTIFICATIONS)
            val configResult = gateway.getConfig()
            val prefsResult = gateway.getPreferences()
            val status =
                when (perm) {
                    PermissionStatus.GRANTED -> PushRegistrationStatus.PROMPT_READY
                    PermissionStatus.DENIED, PermissionStatus.PERMANENTLY_DENIED -> PushRegistrationStatus.DENIED
                    PermissionStatus.UNSUPPORTED -> PushRegistrationStatus.UNSUPPORTED
                }
            val errMsg =
                (configResult as? AppResult.Failure)?.error?.message
                    ?: (prefsResult as? AppResult.Failure)?.error?.message
            _state.update { current ->
                current.copy(
                    status = status,
                    permissionStatus = perm,
                    config = (configResult as? AppResult.Success)?.value ?: current.config,
                    preferences = (prefsResult as? AppResult.Success)?.value ?: current.preferences,
                    errorMessage = errMsg,
                )
            }
            refreshInbox()
            AppResult.Success(_state.value)
        }

    /**
     * Requests OS notification permission (if needed), acquires the native push token via [PushNotificationPort],
     * and registers the device idempotently with `PUT /api/v1/push/devices`.
     */
    suspend fun enablePush(
        metadata: PushDeviceMetadata,
        rationale: String? = null,
    ): AppResult<PushDeviceRecord> =
        opMutex.withLock {
            _state.update { it.copy(status = PushRegistrationStatus.SUBSCRIBING, errorMessage = null) }
            val perm = ensureNotificationPermission(rationale)
            if (perm != PermissionStatus.GRANTED) {
                val deniedStatus =
                    if (perm == PermissionStatus.UNSUPPORTED) {
                        PushRegistrationStatus.UNSUPPORTED
                    } else {
                        PushRegistrationStatus.DENIED
                    }
                _state.update { it.copy(status = deniedStatus, permissionStatus = perm) }
                return@withLock AppResult.Failure(
                    ForbiddenError(resource = "notifications", message = "Notification permission was not granted."),
                )
            }

            when (val tokenRes = pushPort.registerForPush()) {
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            status = PushRegistrationStatus.ERROR,
                            permissionStatus = perm,
                            errorMessage = tokenRes.error.message,
                        )
                    }
                    tokenRes
                }

                is AppResult.Success -> {
                    registerTokenLocked(metadata = metadata, token = tokenRes.value, permission = perm)
                }
            }
        }

    /**
     * Synchronizes a newly rotated FCM or APNs device token directly with the backend.
     */
    suspend fun onTokenRotated(
        metadata: PushDeviceMetadata,
        newToken: String,
    ): AppResult<PushDeviceRecord> =
        opMutex.withLock {
            val perm = permissionPort.checkStatus(OsPermission.NOTIFICATIONS)
            registerTokenLocked(metadata = metadata, token = newToken, permission = perm)
        }

    /**
     * Revokes this device registration on backend (`DELETE /api/v1/push/devices/{deviceId}`) and clears
     * local active device + inbox state. Always invoke on user sign-out to prevent cross-user notification leaks.
     */
    suspend fun revokeOnLogout(deviceId: String): AppResult<Unit> =
        opMutex.withLock {
            val result = gateway.revokeDevice(deviceId)
            _state.update { current ->
                current.copy(
                    status = PushRegistrationStatus.IDLE,
                    activeDevice = null,
                    preferences = null,
                    errorMessage = (result as? AppResult.Failure)?.error?.message,
                )
            }
            _inbox.value = NotificationInboxState()
            result
        }

    /**
     * Updates user category toggles or quiet-hours settings via `PATCH /api/v1/push/preferences`.
     */
    suspend fun updatePreferences(patch: UpdatePushPreferencesInput): AppResult<PushPreferences> {
        val result = gateway.updatePreferences(patch)
        when (result) {
            is AppResult.Success -> {
                _state.update { it.copy(preferences = result.value, errorMessage = null) }
            }

            is AppResult.Failure -> {
                _state.update { it.copy(errorMessage = result.error.message) }
            }
        }
        return result
    }

    /** Refreshes the durable inbox from `GET /api/v1/notifications`. */
    suspend fun refreshInbox(limit: Int = DEFAULT_INBOX_LIMIT): AppResult<NotificationInboxList> {
        _inbox.update { it.copy(isLoading = true, errorMessage = null) }
        val result = gateway.listInbox(unreadOnly = false, limit = limit)
        when (result) {
            is AppResult.Success -> {
                _inbox.value =
                    NotificationInboxState(
                        items = result.value.items,
                        unreadCount = result.value.unreadCount,
                        isLoading = false,
                    )
            }

            is AppResult.Failure -> {
                _inbox.update { it.copy(isLoading = false, errorMessage = result.error.message) }
            }
        }
        return result
    }

    /** Marks the given notification [ids] (or all notifications when [all] is true) as read. */
    suspend fun markRead(
        ids: List<String> = emptyList(),
        all: Boolean = false,
    ): AppResult<MarkNotificationsReadResult> {
        val res = gateway.markRead(MarkNotificationsReadInput(ids = ids, all = all))
        if (res is AppResult.Success) {
            val idSet = ids.toSet()
            _inbox.update { cur ->
                val updatedItems =
                    cur.items.map { item ->
                        if (all || item.id in idSet) item.copy(read = true) else item
                    }
                cur.copy(items = updatedItems, unreadCount = res.value.unreadCount, errorMessage = null)
            }
        }
        return res
    }

    /**
     * Merges a live notification item (from SSE `/api/v1/notifications/stream` or foreground push)
     * into [inbox] without duplicating existing IDs.
     */
    fun applyIncomingNotification(item: NotificationInboxItem) {
        _inbox.update { cur ->
            val exists = cur.items.any { it.id == item.id }
            val nextItems =
                if (exists) {
                    cur.items.map { if (it.id == item.id) item else it }
                } else {
                    listOf(item) + cur.items
                }
            val nextUnread = nextItems.count { !it.read }
            cur.copy(items = nextItems, unreadCount = nextUnread)
        }
    }

    /** Sanitizes a push `click_path` and resolves it into a `:core` [DeepLinkTarget]. */
    fun resolveClickDeepLink(
        clickPath: String?,
        scheme: String = "abeta",
    ): DeepLinkTarget? = PushClickPathSanitizer.toDeepLink(rawPath = clickPath, scheme = scheme)

    private suspend fun ensureNotificationPermission(rationale: String?): PermissionStatus {
        val current = permissionPort.checkStatus(OsPermission.NOTIFICATIONS)
        return if (current == PermissionStatus.GRANTED || current == PermissionStatus.UNSUPPORTED) {
            current
        } else {
            permissionPort.request(OsPermission.NOTIFICATIONS, rationale = rationale)
        }
    }

    private suspend fun registerTokenLocked(
        metadata: PushDeviceMetadata,
        token: String,
        permission: PermissionStatus,
    ): AppResult<PushDeviceRecord> {
        val req =
            PushDeviceRegistration(
                deviceId = metadata.deviceId,
                transport = metadata.transport,
                platform = metadata.platform,
                token = token,
                locale = metadata.locale,
                timezone = metadata.timezone,
                appVersion = metadata.appVersion,
            )
        val regResult = gateway.registerDevice(req)
        when (regResult) {
            is AppResult.Success -> {
                _state.update {
                    it.copy(
                        status = PushRegistrationStatus.SUBSCRIBED,
                        permissionStatus = permission,
                        activeDevice = regResult.value,
                        errorMessage = null,
                    )
                }
            }

            is AppResult.Failure -> {
                _state.update {
                    it.copy(
                        status = PushRegistrationStatus.ERROR,
                        permissionStatus = permission,
                        errorMessage = regResult.error.message,
                    )
                }
            }
        }
        return regResult
    }
}

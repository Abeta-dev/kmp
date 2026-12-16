package dev.abeta.kmp.push

import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.network.sse.SseReconnectPolicy
import kotlinx.coroutines.flow.Flow

/**
 * Dependency-inverted gateway speaking 1:1 to `Abeta-dev/sdui-bff@v0.6.0` push & durable inbox APIs.
 */
interface PushGateway {
    suspend fun getConfig(): AppResult<PushConfig>

    suspend fun registerDevice(registration: PushDeviceRegistration): AppResult<PushDeviceRecord>

    suspend fun revokeDevice(deviceId: String): AppResult<Unit>

    suspend fun listDevices(): AppResult<List<PushDeviceRecord>>

    suspend fun getPreferences(): AppResult<PushPreferences>

    suspend fun updatePreferences(patch: UpdatePushPreferencesInput): AppResult<PushPreferences>

    suspend fun listInbox(
        unreadOnly: Boolean = false,
        limit: Int? = null,
    ): AppResult<NotificationInboxList>

    suspend fun markRead(input: MarkNotificationsReadInput): AppResult<MarkNotificationsReadResult>

    suspend fun recordReceipt(receipt: PushReceiptInput): AppResult<Unit>

    fun streamInbox(
        lastEventId: String? = null,
        reconnectPolicy: SseReconnectPolicy = SseReconnectPolicy(),
    ): Flow<AppResult<NotificationInboxItem>>
}

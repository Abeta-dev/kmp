package dev.abeta.kmp.push

import dev.abeta.kmp.core.error.NetworkError
import dev.abeta.kmp.core.error.SerializationError
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.core.result.flatMap
import dev.abeta.kmp.core.result.map
import dev.abeta.kmp.network.client.HttpMethodType
import dev.abeta.kmp.network.client.HttpRequestBody
import dev.abeta.kmp.network.client.HttpTransport
import dev.abeta.kmp.network.sse.SseReconnectPolicy
import dev.abeta.kmp.network.sse.SseTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private const val PATH_PUSH_CONFIG = "/api/v1/push/config"
private const val PATH_PUSH_DEVICES = "/api/v1/push/devices"
private const val PATH_PUSH_PREFERENCES = "/api/v1/push/preferences"
private const val PATH_PUSH_RECEIPTS = "/api/v1/push/receipts"
private const val PATH_NOTIFICATIONS = "/api/v1/notifications"
private const val PATH_NOTIFICATIONS_READ = "/api/v1/notifications/read"
private const val PATH_NOTIFICATIONS_STREAM = "/api/v1/notifications/stream"

/**
 * Default [PushGateway] backed by `:network`'s [HttpTransport] and optional [SseTransport].
 */
class HttpPushGateway(
    private val transport: HttpTransport,
    private val sseTransport: SseTransport? = null,
    private val headersProvider: () -> Map<String, String> = { emptyMap() },
    private val json: Json = DefaultPushJson,
) : PushGateway {
    override suspend fun getConfig(): AppResult<PushConfig> =
        executeEnvelope(
            method = HttpMethodType.GET,
            path = PATH_PUSH_CONFIG,
            dataSerializer = PushConfig.serializer(),
        )

    override suspend fun registerDevice(registration: PushDeviceRegistration): AppResult<PushDeviceRecord> =
        executeEnvelope(
            method = HttpMethodType.PUT,
            path = PATH_PUSH_DEVICES,
            dataSerializer = PushDeviceRecord.serializer(),
            body = HttpRequestBody.Serialized(registration, PushDeviceRegistration.serializer()),
        )

    override suspend fun revokeDevice(deviceId: String): AppResult<Unit> =
        transport
            .request(
                method = HttpMethodType.DELETE,
                path = "$PATH_PUSH_DEVICES/${encodePushPathSegment(deviceId)}",
                deserializer = BffPushEnvelope.serializer(JsonElement.serializer()),
                headers = headersProvider(),
            ).flatMap { env ->
                if (env.success) {
                    AppResult.Success(Unit)
                } else {
                    AppResult.Failure(NetworkError(message = env.message ?: "Failed to revoke push device."))
                }
            }

    override suspend fun listDevices(): AppResult<List<PushDeviceRecord>> =
        executeEnvelope(
            method = HttpMethodType.GET,
            path = PATH_PUSH_DEVICES,
            dataSerializer = PushDevicesListData.serializer(),
        ).map { it.devices }

    override suspend fun getPreferences(): AppResult<PushPreferences> =
        executeEnvelope(
            method = HttpMethodType.GET,
            path = PATH_PUSH_PREFERENCES,
            dataSerializer = PushPreferences.serializer(),
        )

    override suspend fun updatePreferences(patch: UpdatePushPreferencesInput): AppResult<PushPreferences> =
        executeEnvelope(
            method = HttpMethodType.PATCH,
            path = PATH_PUSH_PREFERENCES,
            dataSerializer = PushPreferences.serializer(),
            body = HttpRequestBody.Serialized(patch, UpdatePushPreferencesInput.serializer()),
        )

    override suspend fun listInbox(
        unreadOnly: Boolean,
        limit: Int?,
    ): AppResult<NotificationInboxList> {
        val params =
            buildMap {
                if (unreadOnly) put("unread_only", "true")
                if (limit != null && limit > 0) put("limit", limit.toString())
            }
        return executeEnvelope(
            method = HttpMethodType.GET,
            path = PATH_NOTIFICATIONS,
            dataSerializer = NotificationInboxList.serializer(),
            queryParams = params,
        )
    }

    override suspend fun markRead(input: MarkNotificationsReadInput): AppResult<MarkNotificationsReadResult> =
        executeEnvelope(
            method = HttpMethodType.POST,
            path = PATH_NOTIFICATIONS_READ,
            dataSerializer = MarkNotificationsReadResult.serializer(),
            body = HttpRequestBody.Serialized(input, MarkNotificationsReadInput.serializer()),
        )

    override suspend fun recordReceipt(receipt: PushReceiptInput): AppResult<Unit> =
        transport
            .request(
                method = HttpMethodType.POST,
                path = PATH_PUSH_RECEIPTS,
                deserializer = BffPushEnvelope.serializer(JsonElement.serializer()),
                headers = headersProvider(),
                body = HttpRequestBody.Serialized(receipt, PushReceiptInput.serializer()),
            ).flatMap { env ->
                if (env.success) {
                    AppResult.Success(Unit)
                } else {
                    AppResult.Failure(NetworkError(message = env.message ?: "Failed to record push receipt."))
                }
            }

    override fun streamInbox(
        lastEventId: String?,
        reconnectPolicy: SseReconnectPolicy,
    ): Flow<AppResult<NotificationInboxItem>> {
        val sse = sseTransport ?: return emptyFlow()
        return sse
            .connect(
                path = PATH_NOTIFICATIONS_STREAM,
                headers = headersProvider(),
                lastEventId = lastEventId,
                reconnectPolicy = reconnectPolicy,
            ).mapNotNull { result -> decodePushSseEvent(result, json) }
    }

    private suspend fun <T> executeEnvelope(
        method: HttpMethodType,
        path: String,
        dataSerializer: KSerializer<T>,
        queryParams: Map<String, String> = emptyMap(),
        body: HttpRequestBody? = null,
    ): AppResult<T> =
        transport
            .request(
                method = method,
                path = path,
                deserializer = BffPushEnvelope.serializer(dataSerializer),
                headers = headersProvider(),
                queryParams = queryParams,
                body = body,
            ).flatMap { env ->
                val data = env.data
                when {
                    !env.success -> {
                        AppResult.Failure(NetworkError(message = env.message ?: "Push API error on $path"))
                    }

                    data == null -> {
                        AppResult.Failure(
                            SerializationError(message = "Push API response missing data envelope for $path"),
                        )
                    }

                    else -> {
                        AppResult.Success(data)
                    }
                }
            }

    companion object {
        val DefaultPushJson: Json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
                explicitNulls = false
            }
    }
}

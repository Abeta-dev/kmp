package dev.abeta.kmp.push

import dev.abeta.kmp.core.error.SerializationError
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.network.sse.SseEvent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private const val SSE_NOTIFICATION_EVENT = "notification"
private const val SSE_DEFAULT_EVENT = "message"
private const val BYTE_MASK = 0xFF
private const val HIGH_NIBBLE_SHIFT = 4
private const val LOW_NIBBLE_MASK = 0x0F
private const val HEX_DIGITS = "0123456789ABCDEF"

@Serializable
internal data class BffPushEnvelope<T>(
    val success: Boolean = true,
    val data: T? = null,
    val error: JsonElement? = null,
    val message: String? = null,
)

@Serializable
internal data class PushDevicesListData(
    val devices: List<PushDeviceRecord> = emptyList(),
)

internal fun decodePushSseEvent(
    result: AppResult<SseEvent>,
    json: Json,
): AppResult<NotificationInboxItem>? =
    when (result) {
        is AppResult.Failure -> {
            result
        }

        is AppResult.Success -> {
            val evt = result.value
            val isNotificationEvent =
                (evt.event == SSE_NOTIFICATION_EVENT || evt.event == SSE_DEFAULT_EVENT) &&
                    evt.data.isNotBlank()
            if (!isNotificationEvent) {
                null
            } else {
                runCatching {
                    json.decodeFromString(NotificationInboxItem.serializer(), evt.data)
                }.fold(
                    onSuccess = { item -> AppResult.Success(item) },
                    onFailure = { err ->
                        AppResult.Failure(
                            SerializationError(
                                message = err.message ?: "Malformed SSE notification payload.",
                            ),
                        )
                    },
                )
            }
        }
    }

internal fun encodePushPathSegment(segment: String): String =
    buildString(segment.length) {
        segment.encodeToByteArray().forEach { byte ->
            val unsigned = byte.toInt() and BYTE_MASK
            val ch = unsigned.toChar()
            val isUnreserved =
                ch in 'A'..'Z' ||
                    ch in 'a'..'z' ||
                    ch in '0'..'9' ||
                    ch == '-' ||
                    ch == '_' ||
                    ch == '.' ||
                    ch == '~'
            if (isUnreserved) {
                append(ch)
            } else {
                append('%')
                append(HEX_DIGITS[unsigned ushr HIGH_NIBBLE_SHIFT])
                append(HEX_DIGITS[unsigned and LOW_NIBBLE_MASK])
            }
        }
    }

package dev.abeta.kmp.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

private const val ANDROID_TIRAMISU_API = 33
private const val ANDROID_OREO_API = 26

actual fun platformPushRuntimeInfo(): PlatformPushRuntimeInfo =
    PlatformPushRuntimeInfo(
        platform = PushPlatformType.ANDROID,
        defaultTransport = PushTransportType.FCM_ANDROID,
        supportsNativePush = true,
        prefersSseInboxStream = false,
    )

/**
 * Android notification channel & API-33 (`POST_NOTIFICATIONS`) helper aligned 1:1 with [DefaultPushChannels].
 */
object AndroidPushChannelHelper {
    /** Returns `true` on Android 13 (API 33+) where runtime `POST_NOTIFICATIONS` permission is required. */
    fun requiresRuntimeNotificationPermission(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        val requiredApi = ANDROID_TIRAMISU_API
        return sdkInt >= requiredApi
    }

    /**
     * Idempotently registers all [channels] on Android 8.0+ (API 26+) so FCM payloads referencing
     * `android.notification.channel_id` route to the expected OS channel and sound/priority tier.
     */
    fun ensureChannels(
        context: Context,
        channels: List<PushChannelSpec> = DefaultPushChannels.all,
    ) {
        if (Build.VERSION.SDK_INT < ANDROID_OREO_API) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val nativeChannels =
            channels.map { spec ->
                NotificationChannel(spec.id, spec.name, mapImportance(spec.importance)).apply {
                    description = spec.description
                    if (spec.bypassesQuietHours) {
                        setBypassDnd(true)
                    }
                }
            }
        manager.createNotificationChannels(nativeChannels)
    }

    private fun mapImportance(importance: PushChannelImportance): Int =
        when (importance) {
            PushChannelImportance.LOW -> NotificationManager.IMPORTANCE_LOW
            PushChannelImportance.DEFAULT -> NotificationManager.IMPORTANCE_DEFAULT
            PushChannelImportance.HIGH -> NotificationManager.IMPORTANCE_HIGH
        }
}

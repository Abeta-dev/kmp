package dev.abeta.kmp.push

import dev.abeta.kmp.core.platform.DeepLinkParser
import dev.abeta.kmp.core.platform.DeepLinkTarget
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val ASCII_CONTROL_MAX = 0x1F
private const val ASCII_DEL = 0x7F
private const val DEFAULT_CLICK_PATH = "/"
private const val DEFAULT_QUIET_START_HOUR = 22
private const val DEFAULT_QUIET_END_HOUR = 7

/**
 * Push delivery transport aligned 1:1 with `Abeta-dev/sdui-bff@v0.6.0` and `@abeta.dev/push@v0.26.0`.
 */
@Serializable
enum class PushTransportType {
    @SerialName("web_vapid")
    WEB_VAPID,

    @SerialName("fcm_web")
    FCM_WEB,

    @SerialName("fcm_android")
    FCM_ANDROID,

    @SerialName("fcm_ios")
    FCM_IOS,

    @SerialName("apns_ios")
    APNS_IOS,
}

/**
 * Client platform classification registered with `PUT /api/v1/push/devices`.
 */
@Serializable
enum class PushPlatformType {
    @SerialName("web_desktop")
    WEB_DESKTOP,

    @SerialName("web_android")
    WEB_ANDROID,

    @SerialName("web_ios_pwa")
    WEB_IOS_PWA,

    @SerialName("android")
    ANDROID,

    @SerialName("ios")
    IOS,

    @SerialName("desktop")
    DESKTOP,
}

/**
 * Push notification urgency / priority tier.
 */
@Serializable
enum class PushPriority {
    @SerialName("low")
    LOW,

    @SerialName("normal")
    NORMAL,

    @SerialName("high")
    HIGH,
}

/**
 * W3C Web Push ECDH/auth key material for `web_vapid` browser devices.
 */
@Serializable
data class WebPushKeys(
    val p256dh: String,
    val auth: String,
)

/**
 * W3C Web Push subscription payload.
 */
@Serializable
data class WebPushSubscription(
    val endpoint: String,
    @SerialName("expiration_time")
    val expirationTime: Long? = null,
    val keys: WebPushKeys,
)

/**
 * Device registration request sent to `PUT /api/v1/push/devices`.
 */
@Serializable
data class PushDeviceRegistration(
    @SerialName("device_id")
    val deviceId: String,
    val transport: PushTransportType,
    val platform: PushPlatformType,
    @SerialName("web_push")
    val webPush: WebPushSubscription? = null,
    val token: String? = null,
    val locale: String = "en-IN",
    val timezone: String = "UTC",
    @SerialName("app_version")
    val appVersion: String = "",
)

/**
 * Registered push device summary returned by `PUT/GET /api/v1/push/devices`.
 */
@Serializable
data class PushDeviceRecord(
    @SerialName("device_id")
    val deviceId: String,
    @SerialName("tenant_id")
    val tenantId: String = "",
    @SerialName("user_id")
    val userId: String = "",
    val transport: PushTransportType,
    val platform: PushPlatformType,
    val locale: String = "",
    val timezone: String = "",
    @SerialName("app_version")
    val appVersion: String = "",
    val active: Boolean = true,
    @SerialName("created_at")
    val createdAt: String = "",
    @SerialName("updated_at")
    val updatedAt: String = "",
)

/**
 * Public tenant push configuration returned by `GET /api/v1/push/config`.
 */
@Serializable
data class PushConfig(
    @SerialName("vapid_public_key")
    val vapidPublicKey: String = "",
    val transports: List<PushTransportType> = emptyList(),
    val categories: List<String> = emptyList(),
    @SerialName("fcm_enabled")
    val fcmEnabled: Boolean = false,
)

/**
 * Per-user notification preferences returned by `GET/PATCH /api/v1/push/preferences`.
 */
@Serializable
data class PushPreferences(
    @SerialName("global_enabled")
    val globalEnabled: Boolean = true,
    val categories: Map<String, Boolean> = emptyMap(),
    @SerialName("quiet_hours_enabled")
    val quietHoursEnabled: Boolean = false,
    @SerialName("quiet_hours_start")
    val quietHoursStart: Int = DEFAULT_QUIET_START_HOUR,
    @SerialName("quiet_hours_end")
    val quietHoursEnd: Int = DEFAULT_QUIET_END_HOUR,
    val timezone: String = "UTC",
    @SerialName("updated_at")
    val updatedAt: String = "",
)

/**
 * Partial preference update payload sent to `PATCH /api/v1/push/preferences`.
 */
@Serializable
data class UpdatePushPreferencesInput(
    @SerialName("global_enabled")
    val globalEnabled: Boolean? = null,
    val categories: Map<String, Boolean>? = null,
    @SerialName("quiet_hours_enabled")
    val quietHoursEnabled: Boolean? = null,
    @SerialName("quiet_hours_start")
    val quietHoursStart: Int? = null,
    @SerialName("quiet_hours_end")
    val quietHoursEnd: Int? = null,
    val timezone: String? = null,
)

/**
 * Durable notification inbox record returned by `GET /api/v1/notifications` and SSE `notification` events.
 */
@Serializable
data class NotificationInboxItem(
    val id: String,
    @SerialName("tenant_id")
    val tenantId: String = "",
    @SerialName("user_id")
    val userId: String = "",
    val category: String = "system",
    val title: String,
    val body: String,
    @SerialName("click_path")
    val clickPath: String = DEFAULT_CLICK_PATH,
    val priority: PushPriority = PushPriority.NORMAL,
    val read: Boolean = false,
    @SerialName("read_at")
    val readAt: String? = null,
    @SerialName("created_at")
    val createdAt: String = "",
)

/**
 * Paginated inbox response returned by `GET /api/v1/notifications`.
 */
@Serializable
data class NotificationInboxList(
    val items: List<NotificationInboxItem> = emptyList(),
    @SerialName("unread_count")
    val unreadCount: Int = 0,
    val total: Int = 0,
)

/**
 * Request body for `POST /api/v1/notifications/read`.
 */
@Serializable
data class MarkNotificationsReadInput(
    val ids: List<String> = emptyList(),
    val all: Boolean = false,
)

/**
 * Response body for `POST /api/v1/notifications/read`.
 */
@Serializable
data class MarkNotificationsReadResult(
    val updated: Int = 0,
    @SerialName("unread_count")
    val unreadCount: Int = 0,
)

/**
 * Delivery/click/dismiss receipt payload sent to `POST /api/v1/push/receipts`.
 */
@Serializable
data class PushReceiptInput(
    @SerialName("notification_id")
    val notificationId: String,
    @SerialName("device_id")
    val deviceId: String? = null,
    val status: String,
)

/**
 * Quick action button inside a [CanonicalNotificationPayload].
 */
@Serializable
data class PushClickAction(
    val action: String,
    val title: String,
    @SerialName("click_path")
    val clickPath: String,
)

/**
 * Canonical cross-platform notification payload envelope (`<= 4 KB` across W3C, FCM & APNs).
 */
@Serializable
data class CanonicalNotificationPayload(
    val v: Int = 1,
    @SerialName("notification_id")
    val notificationId: String,
    val category: String = "system",
    val title: String,
    val body: String,
    @SerialName("click_path")
    val clickPath: String = DEFAULT_CLICK_PATH,
    val tag: String? = null,
    @SerialName("icon_url")
    val iconUrl: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    val actions: List<PushClickAction> = emptyList(),
    @SerialName("badge_count")
    val badgeCount: Int? = null,
    val priority: PushPriority = PushPriority.NORMAL,
    @SerialName("sent_at")
    val sentAt: String = "",
)

/**
 * OS notification channel importance tier (mapped to Android NotificationManager importance / iOS interruption level).
 */
enum class PushChannelImportance {
    LOW,
    DEFAULT,
    HIGH,
}

/**
 * Declarative notification channel specification mapped 1:1 to push categories.
 */
data class PushChannelSpec(
    val id: String,
    val name: String,
    val description: String,
    val importance: PushChannelImportance,
    val bypassesQuietHours: Boolean = false,
)

/**
 * Default notification channels shared across Android NotificationChannels, iOS categories, and BFF preferences.
 */
object DefaultPushChannels {
    val security =
        PushChannelSpec(
            id = "security",
            name = "Security Alerts",
            description = "Sign-ins, password resets, and suspicious account activity.",
            importance = PushChannelImportance.HIGH,
            bypassesQuietHours = true,
        )

    val orders =
        PushChannelSpec(
            id = "orders",
            name = "Orders & Delivery",
            description = "Live dispatch updates, rider arrival, and fulfillment milestones.",
            importance = PushChannelImportance.HIGH,
        )

    val payments =
        PushChannelSpec(
            id = "payments",
            name = "Payments & Billing",
            description = "Settlement receipts, payout confirmations, and invoice reminders.",
            importance = PushChannelImportance.DEFAULT,
        )

    val messages =
        PushChannelSpec(
            id = "messages",
            name = "Direct Messages",
            description = "Support replies, approvals, and team mentions.",
            importance = PushChannelImportance.DEFAULT,
        )

    val promotions =
        PushChannelSpec(
            id = "promotions",
            name = "Offers & Promotions",
            description = "Optional seasonal deals and loyalty updates.",
            importance = PushChannelImportance.LOW,
        )

    val all: List<PushChannelSpec> = listOf(security, orders, payments, messages, promotions)
}

/**
 * Pure open-redirect guard and deep-link normalizer for push notification `click_path` values.
 *
 * Rejects protocol-relative URLs (`//...`), backslashes, external schemes (`javascript:`, `https://evil`),
 * and ASCII control characters before converting valid app-relative paths into [DeepLinkTarget].
 */
object PushClickPathSanitizer {
    /** Returns a safe app-relative path starting with `/` (or `"/"` if [rawPath] is invalid). */
    fun sanitize(rawPath: String?): String {
        val trimmed = rawPath?.trim().orEmpty()
        val isValid =
            trimmed.startsWith("/") &&
                !trimmed.startsWith("//") &&
                '\\' !in trimmed &&
                !containsControlCharacters(trimmed)
        return if (isValid) trimmed else DEFAULT_CLICK_PATH
    }

    /**
     * Converts a push [rawPath] (e.g. `"/orders/PO-4821?tab=items"`) into a normalized [DeepLinkTarget]
     * using `:core`'s [DeepLinkParser], returning `null` if the sanitized path is root `"/"`.
     */
    fun toDeepLink(
        rawPath: String?,
        scheme: String = "abeta",
    ): DeepLinkTarget? {
        val safePath = sanitize(rawPath)
        if (safePath == DEFAULT_CLICK_PATH) return null
        val normalizedScheme = scheme.trim().ifEmpty { "abeta" }
        val withoutLeadingSlash = safePath.removePrefix("/")
        return DeepLinkParser.parse("$normalizedScheme://$withoutLeadingSlash")
    }

    private fun containsControlCharacters(value: String): Boolean =
        value.any { ch ->
            val code = ch.code
            code <= ASCII_CONTROL_MAX || code == ASCII_DEL
        }
}

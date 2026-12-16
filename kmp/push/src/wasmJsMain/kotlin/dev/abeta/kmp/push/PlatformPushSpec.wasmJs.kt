package dev.abeta.kmp.push

actual fun platformPushRuntimeInfo(): PlatformPushRuntimeInfo =
    PlatformPushRuntimeInfo(
        platform = PushPlatformType.WEB_DESKTOP,
        defaultTransport = PushTransportType.WEB_VAPID,
        supportsNativePush = false,
        prefersSseInboxStream = true,
    )

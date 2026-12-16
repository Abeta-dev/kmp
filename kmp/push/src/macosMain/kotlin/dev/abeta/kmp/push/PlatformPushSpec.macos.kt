package dev.abeta.kmp.push

actual fun platformPushRuntimeInfo(): PlatformPushRuntimeInfo =
    PlatformPushRuntimeInfo(
        platform = PushPlatformType.DESKTOP,
        defaultTransport = PushTransportType.APNS_IOS,
        supportsNativePush = true,
        prefersSseInboxStream = true,
    )

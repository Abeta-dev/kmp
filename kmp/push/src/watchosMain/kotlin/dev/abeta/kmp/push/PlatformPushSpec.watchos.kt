package dev.abeta.kmp.push

actual fun platformPushRuntimeInfo(): PlatformPushRuntimeInfo =
    PlatformPushRuntimeInfo(
        platform = PushPlatformType.IOS,
        defaultTransport = PushTransportType.APNS_IOS,
        supportsNativePush = true,
        prefersSseInboxStream = false,
    )

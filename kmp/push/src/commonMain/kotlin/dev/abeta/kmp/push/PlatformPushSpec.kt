@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.push

/**
 * Platform-resolved default push transport and runtime capabilities.
 */
data class PlatformPushRuntimeInfo(
    val platform: PushPlatformType,
    val defaultTransport: PushTransportType,
    val supportsNativePush: Boolean,
    val prefersSseInboxStream: Boolean,
)

/** Returns the target-specific [PlatformPushRuntimeInfo] for the active KMP runtime. */
expect fun platformPushRuntimeInfo(): PlatformPushRuntimeInfo

@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.core.platform

import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSThread
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync

internal inline fun <T> runOnAppleMainThreadSync(crossinline block: () -> T): T {
    if (NSThread.isMainThread) {
        return block()
    }
    var outcome: Result<T>? = null
    dispatch_sync(dispatch_get_main_queue()) {
        outcome = runCatching { block() }
    }
    return checkNotNull(outcome).getOrThrow()
}

internal inline fun postOnAppleMainThread(crossinline block: () -> Unit) {
    if (NSThread.isMainThread) {
        block()
    } else {
        dispatch_async(dispatch_get_main_queue()) {
            block()
        }
    }
}

internal suspend inline fun <T> withAppleMainThread(crossinline block: () -> T): T {
    if (NSThread.isMainThread) {
        return block()
    }
    return suspendCancellableCoroutine { continuation ->
        dispatch_async(dispatch_get_main_queue()) {
            if (!continuation.isActive) return@dispatch_async
            continuation.resumeWith(runCatching { block() })
        }
    }
}

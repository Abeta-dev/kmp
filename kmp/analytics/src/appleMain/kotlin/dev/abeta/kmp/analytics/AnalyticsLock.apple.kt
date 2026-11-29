package dev.abeta.kmp.analytics

import platform.Foundation.NSRecursiveLock

private class AppleAnalyticsLock : AnalyticsLock {
    private val delegate = NSRecursiveLock()

    override fun lock() {
        delegate.lock()
    }

    override fun unlock() {
        delegate.unlock()
    }
}

internal actual fun createAnalyticsLock(): AnalyticsLock = AppleAnalyticsLock()

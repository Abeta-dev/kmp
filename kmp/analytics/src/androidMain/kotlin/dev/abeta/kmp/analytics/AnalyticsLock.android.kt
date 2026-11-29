package dev.abeta.kmp.analytics

import java.util.concurrent.locks.ReentrantLock

private class AndroidAnalyticsLock : AnalyticsLock {
    private val delegate = ReentrantLock()

    override fun lock() {
        delegate.lock()
    }

    override fun unlock() {
        delegate.unlock()
    }
}

internal actual fun createAnalyticsLock(): AnalyticsLock = AndroidAnalyticsLock()

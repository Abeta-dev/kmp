package dev.abeta.kmp.analytics

internal interface AnalyticsLock {
    fun lock()

    fun unlock()
}

internal inline fun <T> AnalyticsLock.withLock(block: () -> T): T {
    lock()
    return try {
        block()
    } finally {
        unlock()
    }
}

internal expect fun createAnalyticsLock(): AnalyticsLock

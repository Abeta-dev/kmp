package dev.abeta.kmp.analytics

private object WasmNoOpAnalyticsLock : AnalyticsLock {
    override fun lock() = Unit

    override fun unlock() = Unit
}

internal actual fun createAnalyticsLock(): AnalyticsLock = WasmNoOpAnalyticsLock

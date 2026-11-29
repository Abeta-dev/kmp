package dev.abeta.kmp.database

import platform.Foundation.NSRecursiveLock

private class AppleDatabaseLock : DatabaseLock {
    private val delegate = NSRecursiveLock()

    override fun lock() {
        delegate.lock()
    }

    override fun unlock() {
        delegate.unlock()
    }
}

internal actual fun createDatabaseLock(): DatabaseLock = AppleDatabaseLock()

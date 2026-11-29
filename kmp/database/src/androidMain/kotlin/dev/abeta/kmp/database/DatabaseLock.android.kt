package dev.abeta.kmp.database

import java.util.concurrent.locks.ReentrantLock

private class AndroidDatabaseLock : DatabaseLock {
    private val delegate = ReentrantLock()

    override fun lock() {
        delegate.lock()
    }

    override fun unlock() {
        delegate.unlock()
    }
}

internal actual fun createDatabaseLock(): DatabaseLock = AndroidDatabaseLock()

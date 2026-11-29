package dev.abeta.kmp.database

internal interface DatabaseLock {
    fun lock()

    fun unlock()
}

internal inline fun <T> DatabaseLock.withLock(block: () -> T): T {
    lock()
    return try {
        block()
    } finally {
        unlock()
    }
}

internal expect fun createDatabaseLock(): DatabaseLock

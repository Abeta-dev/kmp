package dev.abeta.kmp.database

private object WasmNoOpDatabaseLock : DatabaseLock {
    override fun lock() = Unit

    override fun unlock() = Unit
}

internal actual fun createDatabaseLock(): DatabaseLock = WasmNoOpDatabaseLock

package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.core.platform.ConnectivityMonitor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object ConnectivityMonitorLifecycle {
    private val mutex = Mutex()
    private val activeObservers = mutableMapOf<ConnectivityMonitor, Int>()

    @Suppress("TooGenericExceptionCaught")
    suspend fun acquire(monitor: ConnectivityMonitor) {
        mutex.withLock {
            val previous = activeObservers[monitor] ?: 0
            activeObservers[monitor] = previous + 1
            if (previous == 0) {
                try {
                    monitor.start()
                } catch (throwable: Throwable) {
                    activeObservers.remove(monitor)
                    throw throwable
                }
            }
        }
    }

    suspend fun release(monitor: ConnectivityMonitor) {
        mutex.withLock {
            val current = activeObservers[monitor] ?: 0
            if (current <= 1) {
                activeObservers.remove(monitor)
                if (current == 1) {
                    monitor.stop()
                }
            } else {
                activeObservers[monitor] = current - 1
            }
        }
    }
}

package dev.abeta.kmp.core.platform

import android.app.Application
import android.content.Context
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe application [Context] holder used by Android/Wear OS platform actuals across
 * Abeta KMP Kit (`core`, `state`, and `database`).
 *
 * Host applications must call [initialize] once in `Application.onCreate()` (or early in their
 * startup initializer). On a device, `createSecureKeyValueStore` throws if this has not happened,
 * rather than storing secrets without the Android KeyStore. When running in plain-JVM host unit tests
 * without an Android `Context`, [applicationContextOrNull] returns `null` and the other platform
 * actuals degrade to test doubles.
 */
object AbetaAndroidContext {
    private val contextRef = AtomicReference<Context?>(null)

    /**
     * Stores [context]'s application context safely for subsequent KMP platform lookups.
     *
     * @throws IllegalArgumentException if [context] is neither an [Application] nor attached to one.
     */
    fun initialize(context: Context) {
        val appContext =
            runCatching { context.applicationContext }.getOrNull()
                ?: (context as? Application)
        requireNotNull(appContext) {
            "AbetaAndroidContext.initialize requires an attached Context or Application instance."
        }
        contextRef.set(appContext)
    }

    /** Returns the initialized application [Context], or `null` when not yet initialized. */
    fun applicationContextOrNull(): Context? = contextRef.get()
}

@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.analytics

import dev.abeta.kmp.core.error.AppError
import dev.abeta.kmp.core.error.NetworkError
import dev.abeta.kmp.core.error.ValidationError
import dev.abeta.kmp.core.storage.KeyValueStore
import kotlinx.serialization.json.Json

private const val HTTP_CLIENT_ERROR_START = 400
private const val HTTP_CLIENT_ERROR_END = 499
private const val HTTP_REQUEST_TIMEOUT = 408
private const val HTTP_TOO_MANY_REQUESTS = 429

internal fun loadPersistedAnalytics(
    backingStore: KeyValueStore,
    storageKey: String,
    json: Json,
): List<AnalyticsEvent> {
    val raw = backingStore.getString(storageKey) ?: return emptyList()
    return runCatching { json.decodeFromString<List<AnalyticsEvent>>(raw) }.getOrElse { emptyList() }
}

internal fun writePersistedAnalytics(
    backingStore: KeyValueStore,
    storageKey: String,
    json: Json,
    events: List<AnalyticsEvent>,
) {
    if (events.isEmpty()) {
        backingStore.remove(storageKey)
    } else {
        backingStore.putString(storageKey, json.encodeToString(events))
    }
}

internal fun isNonRetryableBatchError(error: AppError): Boolean =
    when (error) {
        is ValidationError -> {
            true
        }

        is NetworkError -> {
            val status = error.statusCode
            status != null &&
                status in HTTP_CLIENT_ERROR_START..HTTP_CLIENT_ERROR_END &&
                status != HTTP_REQUEST_TIMEOUT &&
                status != HTTP_TOO_MANY_REQUESTS
        }

        else -> {
            false
        }
    }

internal val DefaultAnalyticsJson: Json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

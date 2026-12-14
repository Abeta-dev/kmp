package dev.abeta.kmp.network.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable

/**
 * Prioritized base URL candidate evaluated by [RouteFailoverResolver] (lower [priority] is tried first).
 */
@Serializable
data class RouteCandidate(
    val label: String,
    val baseUrl: String,
    val priority: Int,
)

/**
 * Pure multiplatform ordered failover resolver selecting the highest-priority healthy route.
 */
object RouteFailoverResolver {
    /**
     * Sorts non-blank [candidates] by ascending [RouteCandidate.priority] and returns the first
     * candidate for which [probe] returns `true`, or `null` if no candidate is healthy.
     *
     * Non-cancellation probe failures are treated as unhealthy so failover continues deterministically.
     */
    suspend fun resolveFirstHealthy(
        candidates: List<RouteCandidate>,
        probe: suspend (RouteCandidate) -> Boolean,
    ): RouteCandidate? =
        candidates
            .filter { it.baseUrl.isNotBlank() }
            .sortedBy { it.priority }
            .firstOrNull { candidate -> probeSafely(candidate, probe) }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun probeSafely(
        candidate: RouteCandidate,
        probe: suspend (RouteCandidate) -> Boolean,
    ): Boolean {
        currentCoroutineContext().ensureActive()
        return try {
            probe(candidate)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            false
        }
    }
}

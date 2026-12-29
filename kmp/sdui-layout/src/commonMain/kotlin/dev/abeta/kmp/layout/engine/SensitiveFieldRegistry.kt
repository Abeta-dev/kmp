package dev.abeta.kmp.layout.engine

import dev.abeta.kmp.contracts.SnippetDeltaOp
import dev.abeta.kmp.contracts.SnippetEnvelope
import dev.abeta.kmp.state.session.SessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.serialization.json.JsonPrimitive

/**
 * Tracks SDUI form field ids whose values must never be persisted (password keyboards, OTP inputs,
 * and text fields flagged `sensitive`) and registers them with [SessionStore.markTransient].
 */
internal class SensitiveFieldRegistry(
    private val sessionStore: SessionStore,
) {
    private val ids = MutableStateFlow<Set<String>>(emptySet())

    /** Discovers sensitive fields in [snippets] (recursively) and marks newly seen ids transient. */
    fun register(snippets: List<SnippetEnvelope>) {
        val discovered = LayoutFormSeeder.collectSensitiveFieldIds(snippets)
        if (discovered.isEmpty()) return
        val previous = ids.getAndUpdate { it + discovered }
        if (!previous.containsAll(discovered)) {
            sessionStore.markTransient(discovered)
        }
    }

    /** Registers sensitive fields in [snippets], then seeds their initial form values via [LayoutFormSeeder]. */
    fun registerAndSeed(snippets: List<SnippetEnvelope>): Map<String, String> {
        register(snippets)
        return LayoutFormSeeder.extractInitialFormValuesFromSnippets(snippets, sessionStore)
    }

    /** Re-scans [snippets] after a delta patch whose [op] may have inserted or replaced form snippets. */
    fun registerAfterPatch(
        op: SnippetDeltaOp,
        snippets: List<SnippetEnvelope>,
    ) {
        if (op != SnippetDeltaOp.APPEND_TEXT && op != SnippetDeltaOp.UPDATE_PAGE_META) register(snippets)
    }

    /** Returns [values] without sensitive entries, for persistence snapshots. */
    fun withoutSensitive(values: Map<String, String>): Map<String, String> {
        val sensitive = ids.value
        return if (sensitive.isEmpty()) values else values - sensitive
    }

    /** Filters [values] against discovered sensitive ids and writes the safe entries to [sessionStore]. */
    fun restoreIntoSession(values: Map<String, String>): Map<String, String> {
        val safe = withoutSensitive(values)
        if (safe.isNotEmpty()) {
            sessionStore.putAll(safe.mapValues { (_, value) -> JsonPrimitive(value) })
        }
        return safe
    }

    /**
     * Registers a freshly loaded page's sensitive fields, drops sensitive entries an older build may have
     * written into Android `SavedState` from [restored] (and from the session store), then returns the
     * restored values overlaid with the page's seeded initial form values.
     */
    fun seedPage(
        snippets: List<SnippetEnvelope>,
        restored: Map<String, String>,
    ): Map<String, String> {
        register(snippets)
        val safeRestored = dropRestored(restored)
        if (safeRestored.isNotEmpty()) {
            sessionStore.putAll(safeRestored.mapValues { (_, value) -> JsonPrimitive(value) })
        }
        return safeRestored + LayoutFormSeeder.extractInitialFormValuesFromSnippets(snippets, sessionStore)
    }

    private fun dropRestored(restored: Map<String, String>): Map<String, String> {
        val sensitive = restored.keys.filterTo(mutableSetOf()) { it in ids.value }
        if (sensitive.isNotEmpty()) sessionStore.remove(sensitive)
        return if (sensitive.isEmpty()) restored else restored - sensitive
    }
}

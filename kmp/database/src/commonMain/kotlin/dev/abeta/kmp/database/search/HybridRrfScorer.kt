package dev.abeta.kmp.database.search

import kotlinx.serialization.Serializable
import kotlin.math.sqrt

/**
 * Ranked retrieval result produced by [HybridRrfScorer.fuseReciprocalRank].
 */
@Serializable
data class ScoredHit(
    val id: String,
    val score: Double,
    val lexicalRank: Int? = null,
    val vectorRank: Int? = null,
)

/**
 * Pure multiplatform hybrid search utilities combining cosine vector similarity, SQLite FTS5 query
 * sanitization, and Reciprocal Rank Fusion (RRF).
 */
object HybridRrfScorer {
    const val DEFAULT_RRF_K: Int = 60
    const val DEFAULT_LIMIT: Int = 20

    private val FTS5_RESERVED_OPERATORS: Set<String> = setOf("AND", "OR", "NOT", "NEAR")

    /**
     * Computes cosine similarity in `[-1.0, 1.0]` between dense vectors [a] and [b].
     *
     * Returns `0.0` for empty, mismatched-length, zero-magnitude, or non-finite vectors.
     */
    fun cosineSimilarity(
        a: FloatArray,
        b: FloatArray,
    ): Double {
        if (a.isEmpty() || a.size != b.size) {
            return 0.0
        }

        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }

        val denominator = sqrt(normA) * sqrt(normB)
        return if (denominator == 0.0 || !denominator.isFinite() || !dot.isFinite()) {
            0.0
        } else {
            (dot / denominator).coerceIn(-1.0, 1.0)
        }
    }

    /**
     * Strips FTS5 syntax-breaking punctuation while keeping clean Unicode alphanumeric terms and
     * neutralizing standalone uppercase FTS5 boolean operators (`AND`, `OR`, `NOT`, `NEAR`).
     */
    fun sanitizeFtsQuery(raw: String): String {
        val cleaned =
            buildString(raw.length) {
                for (ch in raw) {
                    if (isSafeFtsChar(ch)) {
                        append(ch)
                    } else {
                        append(' ')
                    }
                }
            }

        return cleaned
            .split(' ')
            .asSequence()
            .filter { it.isNotEmpty() }
            .map { token -> if (token in FTS5_RESERVED_OPERATORS) token.lowercase() else token }
            .joinToString(separator = " ")
    }

    /**
     * Fuses ranked [lexicalIds] and [vectorIds] using weighted Reciprocal Rank Fusion:
     * `score = lexicalWeight / (k + lexicalRank) + vectorWeight / (k + vectorRank)` with 1-based ranks.
     *
     * Non-positive [k] is clamped to `1`; negative or non-finite weights are clamped to `0.0`.
     */
    @Suppress("LongParameterList")
    fun fuseReciprocalRank(
        lexicalIds: List<String>,
        vectorIds: List<String>,
        k: Int = DEFAULT_RRF_K,
        lexicalWeight: Double = 1.0,
        vectorWeight: Double = 1.0,
        limit: Int = DEFAULT_LIMIT,
    ): List<ScoredHit> {
        if (limit <= 0) {
            return emptyList()
        }

        val safeK = k.coerceAtLeast(1).toDouble()
        val safeLexicalWeight = sanitizeWeight(lexicalWeight)
        val safeVectorWeight = sanitizeWeight(vectorWeight)
        val accumulators = LinkedHashMap<String, MutableHit>()

        lexicalIds
            .asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .forEachIndexed { index, id ->
                val rank = index + 1
                val hit = accumulators.getOrPut(id) { MutableHit(id) }
                hit.lexicalRank = rank
                hit.score += safeLexicalWeight / (safeK + rank)
            }

        vectorIds
            .asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .forEachIndexed { index, id ->
                val rank = index + 1
                val hit = accumulators.getOrPut(id) { MutableHit(id) }
                hit.vectorRank = rank
                hit.score += safeVectorWeight / (safeK + rank)
            }

        return accumulators.values
            .map { it.toScoredHit() }
            .sortedWith(
                compareByDescending<ScoredHit> { it.score }
                    .thenBy { minOf(it.lexicalRank ?: Int.MAX_VALUE, it.vectorRank ?: Int.MAX_VALUE) }
                    .thenBy { it.id },
            ).take(limit)
    }

    private fun sanitizeWeight(weight: Double): Double = if (weight.isFinite() && weight > 0.0) weight else 0.0

    private fun isSafeFtsChar(ch: Char): Boolean =
        ch.isLetterOrDigit() ||
            ch.category == CharCategory.NON_SPACING_MARK ||
            ch.category == CharCategory.COMBINING_SPACING_MARK

    private class MutableHit(
        val id: String,
    ) {
        var score: Double = 0.0
        var lexicalRank: Int? = null
        var vectorRank: Int? = null

        fun toScoredHit(): ScoredHit =
            ScoredHit(
                id = id,
                score = score,
                lexicalRank = lexicalRank,
                vectorRank = vectorRank,
            )
    }
}

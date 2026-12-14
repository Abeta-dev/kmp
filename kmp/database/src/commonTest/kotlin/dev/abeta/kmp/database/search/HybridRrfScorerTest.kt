package dev.abeta.kmp.database.search

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HybridRrfScorerTest {
    @Test
    fun cosineSimilarityHandlesIdenticalOrthogonalOppositeAndDegenerateVectors() {
        assertClose(1.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(1f, 2f, 3f), floatArrayOf(2f, 4f, 6f)))
        assertClose(0.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)))
        assertClose(-1.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(3f, -4f), floatArrayOf(-3f, 4f)))
        assertEquals(0.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(), floatArrayOf()))
        assertEquals(0.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(1f, 2f), floatArrayOf(1f)))
        assertEquals(0.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(0f, 0f), floatArrayOf(1f, 2f)))
    }

    @Test
    fun sanitizeFtsQueryStripsPunctuationAndNeutralizesFtsOperators() {
        assertEquals(
            "foo bar baz quoted start 2",
            HybridRrfScorer.sanitizeFtsQuery("""foo:bar (baz)* "quoted" ^start+2?"""),
        )
        assertEquals(
            "milk and bread or butter not jam near toast",
            HybridRrfScorer.sanitizeFtsQuery("milk AND bread OR butter NOT jam NEAR toast"),
        )
        assertEquals("", HybridRrfScorer.sanitizeFtsQuery("   *** ::: () [] ---   "))
        assertEquals("Kotlin Multiplatform café", HybridRrfScorer.sanitizeFtsQuery("Kotlin, Multiplatform! café."))
    }

    @Test
    fun fuseReciprocalRankCombinesScoresDeduplicatesAndRespectsWeightsAndLimit() {
        val hits =
            HybridRrfScorer.fuseReciprocalRank(
                lexicalIds = listOf("doc-a", "doc-b", "doc-a", "doc-d"),
                vectorIds = listOf("doc-b", "doc-c"),
                k = 60,
                lexicalWeight = 1.0,
                vectorWeight = 1.0,
                limit = 3,
            )

        assertEquals(listOf("doc-b", "doc-a", "doc-c"), hits.map { it.id })

        val docB = hits[0]
        assertEquals(2, docB.lexicalRank)
        assertEquals(1, docB.vectorRank)
        assertClose((1.0 / 62.0) + (1.0 / 61.0), docB.score)

        val docA = hits[1]
        assertEquals(1, docA.lexicalRank)
        assertNull(docA.vectorRank)
        assertClose(1.0 / 61.0, docA.score)

        val docC = hits[2]
        assertNull(docC.lexicalRank)
        assertEquals(2, docC.vectorRank)
        assertClose(1.0 / 62.0, docC.score)
    }

    @Test
    fun fuseReciprocalRankHonorsCustomWeightsAndZeroLimit() {
        val vectorHeavy =
            HybridRrfScorer.fuseReciprocalRank(
                lexicalIds = listOf("lex-top"),
                vectorIds = listOf("vec-top"),
                k = 10,
                lexicalWeight = 0.5,
                vectorWeight = 2.0,
            )
        assertEquals(listOf("vec-top", "lex-top"), vectorHeavy.map { it.id })
        assertClose(2.0 / 11.0, vectorHeavy[0].score)
        assertClose(0.5 / 11.0, vectorHeavy[1].score)

        assertTrue(HybridRrfScorer.fuseReciprocalRank(listOf("a"), listOf("b"), limit = 0).isEmpty())
    }

    @Test
    fun cosineSimilarityReturnsZeroForNonFiniteInputs() {
        assertEquals(0.0, HybridRrfScorer.cosineSimilarity(floatArrayOf(Float.NaN, 1f), floatArrayOf(1f, 1f)))
        assertEquals(
            0.0,
            HybridRrfScorer.cosineSimilarity(floatArrayOf(Float.POSITIVE_INFINITY, 1f), floatArrayOf(1f, 1f)),
        )
        assertEquals(
            0.0,
            HybridRrfScorer.cosineSimilarity(floatArrayOf(Float.NEGATIVE_INFINITY, 1f), floatArrayOf(0f, 1f)),
        )
    }

    @Test
    fun sanitizeFtsQueryNeutralizesComplexFts5InjectionPayloads() {
        assertEquals(
            "near milk bread 5",
            HybridRrfScorer.sanitizeFtsQuery("NEAR(milk bread, 5)"),
        )
        assertEquals(
            "col1 col2 term not secret",
            HybridRrfScorer.sanitizeFtsQuery("-{col1 col2}:term NOT \"secret"),
        )
    }

    @Test
    fun fuseReciprocalRankClampsNegativeOrNonFiniteWeightsAndNonPositiveK() {
        val negativeWeights =
            HybridRrfScorer.fuseReciprocalRank(
                lexicalIds = listOf("doc-1", "doc-2"),
                vectorIds = listOf("doc-2", "doc-3"),
                k = 0,
                lexicalWeight = -2.0,
                vectorWeight = 1.0,
            )
        // Negative lexical weight is clamped to 0.0; k=0 is clamped to 1; no ranking inversion occurs.
        assertEquals(listOf("doc-2", "doc-3", "doc-1"), negativeWeights.map { it.id })
        assertTrue(negativeWeights.all { it.score.isFinite() && it.score >= 0.0 })
        assertClose(1.0 / 2.0, negativeWeights[0].score)
        assertClose(1.0 / 3.0, negativeWeights[1].score)
        assertClose(0.0, negativeWeights[2].score)

        val nonFiniteWeights =
            HybridRrfScorer.fuseReciprocalRank(
                lexicalIds = listOf("lex-a"),
                vectorIds = listOf("vec-b"),
                k = -10,
                lexicalWeight = Double.NaN,
                vectorWeight = Double.POSITIVE_INFINITY,
            )
        assertTrue(nonFiniteWeights.all { it.score.isFinite() && it.score == 0.0 })
    }

    private fun assertClose(
        expected: Double,
        actual: Double,
        tolerance: Double = 1e-9,
    ) {
        assertTrue(
            abs(expected - actual) <= tolerance,
            "Expected $expected ± $tolerance, got $actual",
        )
    }
}

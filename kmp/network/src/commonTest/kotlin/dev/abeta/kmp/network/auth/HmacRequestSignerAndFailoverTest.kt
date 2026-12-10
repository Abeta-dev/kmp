package dev.abeta.kmp.network.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HmacRequestSignerAndFailoverTest {
    @Test
    fun sha256MatchesNistFips180TestVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HmacRequestSigner.sha256Hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HmacRequestSigner.sha256Hex("abc".encodeToByteArray()),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            HmacRequestSigner.sha256Hex(
                "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray(),
            ),
        )
        // 55-byte single-block boundary (55 + 1 + 8 = 64 bytes)
        assertEquals(
            "9f4390f8d30c2dd92ec9f095b65e2b9ae9b0a925a5258e241c9f1e910f734318",
            HmacRequestSigner.sha256Hex("a".repeat(55).encodeToByteArray()),
        )
        // 64-byte full-block boundary (spills padding into second 64-byte block)
        assertEquals(
            "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
            HmacRequestSigner.sha256Hex("a".repeat(64).encodeToByteArray()),
        )
    }

    @Test
    fun hmacSha256MatchesRfc4231TestVectorsIncludingLongKeys() {
        // RFC 4231 Test Case 1
        assertEquals(
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7",
            HmacRequestSigner.hmacSha256Hex(
                secret = ByteArray(20) { 0x0b },
                message = "Hi There".encodeToByteArray(),
            ),
        )
        // RFC 4231 Test Case 2
        assertEquals(
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            HmacRequestSigner.hmacSha256Hex(
                secret = "Jefe".encodeToByteArray(),
                message = "what do ya want for nothing?".encodeToByteArray(),
            ),
        )
        // RFC 4231 Test Case 3
        assertEquals(
            "773ea91e36800e46854db8ebd09181a72959098b3ef8c122d9635514ced565fe",
            HmacRequestSigner.hmacSha256Hex(
                secret = ByteArray(20) { 0xaa.toByte() },
                message = ByteArray(50) { 0xdd.toByte() },
            ),
        )
        // RFC 4231 Test Case 6 (key length 131 > 64-byte SHA-256 block size)
        assertEquals(
            "60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54",
            HmacRequestSigner.hmacSha256Hex(
                secret = ByteArray(131) { 0xaa.toByte() },
                message = "Test Using Larger Than Block-Size Key - Hash Key First".encodeToByteArray(),
            ),
        )
    }

    @Test
    fun signRequestFollowsCanonicalFormatAndConstantTimeEqualsValidatesMatches() {
        val secret = "super-secret-signing-key"
        val body = """{"delta":true}""".encodeToByteArray()
        val bodyHash = HmacRequestSigner.sha256Hex(body)
        val canonical = "POST\n/api/v1/sync\n1733822762\nnonce-123\n$bodyHash"
        val expected = HmacRequestSigner.hmacSha256Hex(secret.encodeToByteArray(), canonical.encodeToByteArray())

        val signed =
            HmacRequestSigner.signRequest(
                secret = secret,
                method = "post",
                path = "/api/v1/sync",
                timestamp = "1733822762",
                nonce = "nonce-123",
                body = body,
            )

        assertEquals(expected, signed)
        assertTrue(HmacRequestSigner.constantTimeEquals(expected, signed))
        assertFalse(HmacRequestSigner.constantTimeEquals(expected, signed.dropLast(1) + "0"))
        assertFalse(HmacRequestSigner.constantTimeEquals(expected, expected + "a"))
        assertTrue(HmacRequestSigner.constantTimeEquals("", ""))
    }

    @Test
    fun verifyRequestValidatesCanonicalSignaturesAndRejectsInvalidInputs() {
        val secret = "super-secret-signing-key"
        val body = """{"delta":true}""".encodeToByteArray()
        val signed =
            HmacRequestSigner.signRequest(
                secret = secret,
                method = "post",
                path = "/api/v1/sync",
                timestamp = "1733822762",
                nonce = "nonce-123",
                body = body,
            )

        assertTrue(
            HmacRequestSigner.verifyRequest(
                secret = secret,
                method = " POST ",
                path = "/api/v1/sync",
                timestamp = "1733822762",
                nonce = "nonce-123",
                body = body,
                providedSignatureHex = signed.uppercase(),
            ),
        )
        assertFalse(
            HmacRequestSigner.verifyRequest(
                secret = "",
                method = "POST",
                path = "/api/v1/sync",
                timestamp = "1733822762",
                nonce = "nonce-123",
                body = body,
                providedSignatureHex = signed,
            ),
        )
        assertFalse(
            HmacRequestSigner.verifyRequest(
                secret = secret,
                method = "POST",
                path = "/api/v1/sync",
                timestamp = "1733822762",
                nonce = "nonce-123",
                body = """{"delta":false}""".encodeToByteArray(),
                providedSignatureHex = signed,
            ),
        )
        assertFalse(
            HmacRequestSigner.verifyRequest(
                secret = secret,
                method = "POST",
                path = "/api/v1/sync",
                timestamp = "1733822762",
                nonce = "nonce-123",
                body = body,
                providedSignatureHex = "not-valid-hex",
            ),
        )
    }

    @Test
    fun routeFailoverResolverRethrowsCancellationException() =
        runTest {
            val candidates = listOf(RouteCandidate(label = "lan", baseUrl = "https://192.168.1.50", priority = 1))
            assertFailsWith<CancellationException> {
                RouteFailoverResolver.resolveFirstHealthy(candidates) {
                    throw CancellationException("caller cancelled")
                }
            }
        }

    @Test
    fun routeFailoverResolverProbesInAscendingPriorityAndStopsAtFirstHealthy() =
        runTest {
            val probed = mutableListOf<String>()
            val cloud = RouteCandidate(label = "cloud", baseUrl = "https://relay.example.com", priority = 30)
            val lan = RouteCandidate(label = "lan", baseUrl = "https://192.168.1.50:8443", priority = 10)
            val vpn = RouteCandidate(label = "vpn", baseUrl = "https://100.64.0.10:8443", priority = 20)
            val blank = RouteCandidate(label = "blank", baseUrl = "   ", priority = 1)

            val selected =
                RouteFailoverResolver.resolveFirstHealthy(listOf(cloud, vpn, blank, lan)) { candidate ->
                    probed.add(candidate.label)
                    when (candidate.label) {
                        "lan" -> error("LAN unreachable")
                        "vpn" -> true
                        else -> true
                    }
                }

            assertEquals(vpn, selected)
            assertEquals(listOf("lan", "vpn"), probed)
        }

    @Test
    fun routeFailoverResolverReturnsNullWhenNoCandidateIsHealthy() =
        runTest {
            val candidates =
                listOf(
                    RouteCandidate(label = "lan", baseUrl = "https://192.168.1.50", priority = 1),
                    RouteCandidate(label = "cloud", baseUrl = "https://cloud.example.com", priority = 2),
                )
            val selected = RouteFailoverResolver.resolveFirstHealthy(candidates) { false }
            assertNull(selected)
        }
}

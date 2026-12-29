package dev.abeta.kmp.network.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Vectors were produced with `go-libs` `hmacauth.SignCanonicalRequest` (HMACAUTH-SHA256-HOST-V1) so the
 * Kotlin signer stays byte-compatible with Go BFF verification.
 */
class HmacCanonicalRequestTest {
    private val secret = "super-secret-signing-key"
    private val now = 1_733_822_762L

    private fun fullRequest(
        host: String = "API.Abeta.dev.:443",
        timestamp: String = now.toString(),
        headers: Map<String, List<String>> =
            mapOf(
                "Content-Type" to listOf(" application/json "),
                "X-Tenant" to listOf("acme", "beta"),
            ),
    ) = HmacCanonicalRequest(
        method = "post",
        host = host,
        path = "/api/v1/sync",
        timestamp = timestamp,
        nonce = "nonce-123",
        body = """{"delta":true}""".encodeToByteArray(),
        rawQuery = "b=2&a=hello+world&a=%7E1&c",
        headers = headers,
        signedHeaders = listOf("X-Tenant", "content-type", "x-missing"),
    )

    @Test
    fun matchesGoLibsHostCoveringVectors() {
        assertEquals(
            "3e2063bd9fe56cf2456a5835fbb49c0b5b836a2f2d3051f58db6913c24569564",
            HmacRequestSigner.signCanonicalRequest(secret, fullRequest()),
        )
        assertEquals(
            "2fa66d3f174277abfed78b27c1e3c8d891b5fa99ff186c70a32ecf6aa4df6920",
            HmacRequestSigner.signCanonicalRequest(
                secret,
                HmacCanonicalRequest(
                    method = "GET",
                    host = "bff.abeta.dev",
                    path = "/api/v1/screens/home",
                    timestamp = now.toString(),
                    nonce = "n-1",
                ),
            ),
        )
        // Unparseable (semicolon) queries are signed verbatim, as in Go.
        assertEquals(
            "5aee0da21e658b1f7f8f398cf2b2da78cc0b510c8537223083d44d7807d42fa8",
            HmacRequestSigner.signCanonicalRequest(
                "k",
                HmacCanonicalRequest(
                    method = "GET",
                    host = "h",
                    path = "/",
                    timestamp = "1",
                    nonce = "n",
                    rawQuery = "x=1;y=2",
                ),
            ),
        )
    }

    @Test
    fun canonicalHelpersMirrorGo() {
        assertEquals("a=hello+world&a=~1&b=2&c=", HmacCanonicalizer.canonicalQuery("b=2&a=hello+world&a=%7E1&c"))
        assertEquals("api.abeta.dev:443", HmacCanonicalizer.canonicalHost("API.Abeta.dev.:443"))
        assertEquals("api.abeta.dev", HmacCanonicalizer.canonicalHost(" api.abeta.dev: "))
        assertEquals("[::1]", HmacCanonicalizer.canonicalHost("[::1]"))
        assertEquals("%zz", HmacCanonicalizer.canonicalQuery("%zz"))
    }

    @Test
    fun signatureBindsHostAndSignedHeaders() {
        val base = HmacRequestSigner.signCanonicalRequest(secret, fullRequest())
        assertNotEquals(base, HmacRequestSigner.signCanonicalRequest(secret, fullRequest(host = "evil.example")))
        assertNotEquals(
            base,
            HmacRequestSigner.signCanonicalRequest(secret, fullRequest(headers = mapOf("X-Tenant" to listOf("acme")))),
        )
        // Host canonicalization: case, trailing dot, and header-name case do not change the signature.
        assertEquals(base, HmacRequestSigner.signCanonicalRequest(secret, fullRequest(host = "api.abeta.dev:443")))
    }

    @Test
    fun verifyEnforcesReplayWindowAndRejectsTampering() {
        val request = fullRequest()
        val signature = HmacRequestSigner.signCanonicalRequest(secret, request)

        val upper = signature.uppercase()
        assertTrue(HmacRequestSigner.verifyCanonicalRequest(secret, request, upper, nowEpochSeconds = now))
        assertTrue(HmacRequestSigner.verifyCanonicalRequest(secret, request, signature, nowEpochSeconds = now + 300))
        assertFalse(HmacRequestSigner.verifyCanonicalRequest(secret, request, signature, nowEpochSeconds = now + 301))
        assertFalse(HmacRequestSigner.verifyCanonicalRequest(secret, request, signature, nowEpochSeconds = now - 301))
        assertFalse(
            HmacRequestSigner.verifyCanonicalRequest(
                secret,
                fullRequest(host = "evil.example"),
                signature,
                nowEpochSeconds = now,
            ),
        )
        assertFalse(HmacRequestSigner.verifyCanonicalRequest("", request, signature, nowEpochSeconds = now))
        assertFalse(HmacRequestSigner.verifyCanonicalRequest(secret, request, "not-hex", nowEpochSeconds = now))
        assertFalse(
            HmacRequestSigner.verifyCanonicalRequest(
                secret,
                fullRequest(timestamp = "2024-12-10T09:26:02Z"),
                signature,
                nowEpochSeconds = now,
            ),
        )
    }

    @Test
    fun signRejectsInvalidInputs() {
        assertFailsWith<IllegalArgumentException> { HmacRequestSigner.signCanonicalRequest("", fullRequest()) }
        assertFailsWith<IllegalArgumentException> {
            HmacRequestSigner.signCanonicalRequest(secret, fullRequest(host = " "))
        }
        assertFailsWith<IllegalArgumentException> {
            HmacRequestSigner.signCanonicalRequest(secret, fullRequest(host = "user@api.abeta.dev"))
        }
        assertFailsWith<IllegalArgumentException> {
            HmacRequestSigner.signCanonicalRequest(
                secret,
                fullRequest(headers = mapOf("X-Tenant" to listOf("acme\r\nX-Injected: 1"))),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            HmacRequestSigner.signCanonicalRequest(
                secret,
                HmacCanonicalRequest(
                    method = "GET",
                    host = "h",
                    path = "/",
                    timestamp = "1",
                    nonce = "n",
                    signedHeaders = listOf("bad header"),
                ),
            )
        }
    }
}

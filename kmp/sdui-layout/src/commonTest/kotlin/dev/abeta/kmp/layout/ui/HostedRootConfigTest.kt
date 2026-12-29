package dev.abeta.kmp.layout.ui

import dev.abeta.kmp.network.ports.AuthTokenProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HostedRootConfigTest {
    @Test
    fun blankBaseUrlWithoutOfflinePreviewFailsLoudly() {
        listOf(null, "", "   ").forEach { blank ->
            val error =
                assertFailsWith<IllegalArgumentException> { resolveHostedBaseUrl(blank, offlinePreview = false) }
            assertTrue(error.message.orEmpty().contains("offlinePreview"))
        }
    }

    @Test
    fun blankBaseUrlWithExplicitOfflinePreviewUsesDemoScreens() {
        assertNull(resolveHostedBaseUrl("  ", offlinePreview = true))
    }

    @Test
    fun nonBlankBaseUrlIsTrimmedAndAlwaysWins() {
        val padded = " https://bff.example.com "
        assertEquals("https://bff.example.com", resolveHostedBaseUrl(padded, offlinePreview = false))
        assertEquals("https://bff.example.com", resolveHostedBaseUrl("https://bff.example.com", offlinePreview = true))
    }

    @Test
    fun offlinePreviewStripsAuthHeadersAndCertificatePins() {
        val provider =
            object : AuthTokenProvider {
                override suspend fun accessToken(): String = "secret-bearer"

                override suspend fun refreshToken(): String? = null
            }
        val options =
            HostedNetworkOptions(
                authTokenProvider = provider,
                extraHeaders = mapOf("X-Api-Key" to "top-secret"),
                certificatePins = mapOf("bff.example.com" to listOf("sha256/abc")),
            )

        val offline = options.forResolvedBaseUrl(null)
        assertNull(offline.authTokenProvider)
        assertTrue(offline.extraHeaders.isEmpty())
        assertTrue(offline.certificatePins.isEmpty())

        val live = options.forResolvedBaseUrl("https://bff.example.com")
        assertSame(provider, live.authTokenProvider)
        assertEquals(options.extraHeaders, live.extraHeaders)
        assertEquals(options.certificatePins, live.certificatePins)
    }
}

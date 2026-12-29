package dev.abeta.kmp.layout.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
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
}

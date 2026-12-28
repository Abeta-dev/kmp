package dev.abeta.kmp.core.security

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecretScrubberTest {
    @Test
    fun scrubsGoogleVerificationCodes() {
        val result = SecretScrubber.scrubOtpsAndSecrets("G-482910 is your Google verification code.")
        assertEquals("[REDACTED] is your Google verification code.", result.text)
        assertEquals(1, result.redactedCount)
    }

    @Test
    fun scrubsContextAnchoredOtpsMpinsCvvsAndPasscodes() {
        val text =
            "Your OTP is 482910. MPIN: 1234, CVV 987, passcode - 849201, " +
                "and verification code: 12345678. Also 654321 is your login code."
        val result = SecretScrubber.scrubOtpsAndSecrets(text)

        assertFalse(result.text.contains("482910"))
        assertFalse(result.text.contains("1234"))
        assertFalse(result.text.contains("987"))
        assertFalse(result.text.contains("849201"))
        assertFalse(result.text.contains("12345678"))
        assertFalse(result.text.contains("654321"))
        assertEquals(6, result.redactedCount)
    }

    @Test
    fun scrubsOtpAfterClauseWhilePreservingCurrencyAmountsAndDates() {
        val text =
            "Your OTP for Rs. 1500 payment of ₹1,499 (\$49.99) on 2026-12-10 is 739201. " +
                "Order total is 4500."
        val result = SecretScrubber.scrubOtpsAndSecrets(text)

        assertFalse(result.text.contains("739201"))
        assertTrue(result.text.contains("Rs. 1500"))
        assertTrue(result.text.contains("₹1,499"))
        assertTrue(result.text.contains("\$49.99"))
        assertTrue(result.text.contains("2026-12-10"))
        assertTrue(result.text.contains("Order total is 4500."))
        assertEquals(1, result.redactedCount)
    }

    @Test
    fun scrubsBearerTokensAndCommonApiKeys() {
        val text =
            "Authorization: Bearer abcdefghij0123456789xyz " +
                "openai=sk-proj-abc1234567890xyz9876 " +
                "google=AIzaSyD1234567890abcdefGHIJKL " +
                "github=ghp_1234567890abcdefghijKLMNOP"
        val result = SecretScrubber.scrubOtpsAndSecrets(text)

        assertTrue(result.text.contains("Bearer [REDACTED]"))
        assertFalse(result.text.contains("abcdefghij0123456789xyz"))
        assertFalse(result.text.contains("sk-proj-"))
        assertFalse(result.text.contains("AIzaSyD"))
        assertFalse(result.text.contains("ghp_1234"))
        assertEquals(4, result.redactedCount)
    }

    @Test
    fun preservesNormalCurrencyDatesAndPlainNumbersWithoutRedaction() {
        val input =
            "Paid ₹1,499 and Rs. 500 plus \$49.99 on 2026-12-10 for order 987654. " +
                "Short Bearer abc123 stays untouched."
        val result = SecretScrubber.scrubOtpsAndSecrets(input)

        assertEquals(input, result.text)
        assertEquals(0, result.redactedCount)
    }

    @Test
    fun scrubsClauseOtpAfterParentheticalColonAndEqualsWhileProtectingCurrency() {
        val text =
            "OTP (login) : 123456 and verification code (SMS) = 482910. " +
                "PIN is ₹1,500.00 and OTP is $49.99."
        val result = SecretScrubber.scrubOtpsAndSecrets(text)

        assertFalse(result.text.contains("123456"))
        assertFalse(result.text.contains("482910"))
        assertTrue(result.text.contains("₹1,500.00"))
        assertTrue(result.text.contains("\$49.99"))
        assertEquals(2, result.redactedCount)
    }

    @Test
    fun handlesEmptyInputSafely() {
        val result = SecretScrubber.scrubOtpsAndSecrets("")
        assertEquals("", result.text)
        assertEquals(0, result.redactedCount)
    }

    @Test
    fun scrubsStandaloneJwtsUrlEncodedBearerAndFineGrainedPatKeys() {
        val jwt =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9." +
                "eyJzdWIiOiIxMjM0NTY3ODkwIn0." +
                "SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
        val text =
            "id_token=$jwt " +
                "auth=Bearer%20abcdefghij0123456789xyz " +
                "header=bearer short12345%2B67890abcdefghij%3D " +
                "openai=sk-proj-abc1234567890- " +
                "pat=github_pat_11ABCDEFG0123456789_abcdefg"

        val result = SecretScrubber.scrubOtpsAndSecrets(text)

        assertFalse(result.text.contains("eyJhbGci"))
        assertFalse(result.text.contains("abcdefghij0123456789xyz"))
        assertFalse(result.text.contains("short12345"))
        assertFalse(result.text.contains("%3D"))
        assertFalse(result.text.contains("sk-proj-"))
        assertFalse(result.text.contains("github_pat_"))
        assertTrue(result.text.contains("Bearer%20[REDACTED]"))
        assertTrue(result.text.contains("bearer [REDACTED]"))
        assertEquals(5, result.redactedCount)

        // Bearer-prefixed JWT is redacted once rather than double-counted.
        val bearerJwt = SecretScrubber.scrubOtpsAndSecrets("Authorization: Bearer $jwt")
        assertEquals("Authorization: Bearer [REDACTED]", bearerJwt.text)
        assertEquals(1, bearerJwt.redactedCount)
    }

    @Test
    fun scrubsQuotedAndJsonCredentialsWhileProtectingLeadingCurrencyBeforeKeywords() {
        val jsonPayload = """{"otp": "482910", "cvv": "987", "cvc": 321, "note": "Paid Rs. 1500 pin charge"}"""
        val result = SecretScrubber.scrubOtpsAndSecrets(jsonPayload)

        assertFalse(result.text.contains("482910"))
        assertFalse(result.text.contains("987"))
        assertFalse(result.text.contains("321"))
        assertTrue(result.text.contains("Paid Rs. 1500 pin charge"))
        assertEquals(3, result.redactedCount)

        val leadingCurrency = SecretScrubber.scrubOtpsAndSecrets("Paid INR 4500 pin and USD 1200 PIN.")
        assertEquals("Paid INR 4500 pin and USD 1200 PIN.", leadingCurrency.text)
        assertEquals(0, leadingCurrency.redactedCount)

        val quotedLeading = SecretScrubber.scrubOtpsAndSecrets("""Use "654321" is your login code.""")
        assertEquals("""Use "[REDACTED]" is your login code.""", quotedLeading.text)
        assertEquals(1, quotedLeading.redactedCount)
    }

    @Test
    fun handlesAdversarialWhitespaceWithoutQuadraticBacktracking() {
        val adversarial = "OTP" + " ".repeat(20_000) + "X CVV" + " ".repeat(20_000) + "Y"
        val result = SecretScrubber.scrubOtpsAndSecrets(adversarial)

        assertEquals(adversarial, result.text)
        assertEquals(0, result.redactedCount)
    }

    @Test
    fun scrubsHttpBasicAuthCredentialsWhilePreservingOrdinaryBasicPhrases() {
        for (credPair in listOf("alice:s3cret!", "a:123", ":api_secret", "user:pass")) {
            val encoded = Base64.Default.encode(credPair.encodeToByteArray())
            val input = "Authorization: Basic $encoded sent"
            val result = SecretScrubber.scrubOtpsAndSecrets(input)

            assertEquals(1, result.redactedCount, "Expected redaction for $credPair")
            assertFalse(result.text.contains(encoded), "Credential leaked in ${result.text}")
            assertEquals("Authorization: Basic [REDACTED_TOKEN] sent", result.text)
        }

        val lowercaseBasic = Base64.Default.encode("admin:topsecret".encodeToByteArray())
        val lowerResult = SecretScrubber.scrubOtpsAndSecrets("header=basic $lowercaseBasic")
        assertEquals("header=Basic [REDACTED_TOKEN]", lowerResult.text)
        assertEquals(1, lowerResult.redactedCount)

        val urlEncodedSpace = SecretScrubber.scrubOtpsAndSecrets("auth=Basic%20$lowercaseBasic")
        assertEquals("auth=Basic [REDACTED_TOKEN]", urlEncodedSpace.text)
        assertEquals(1, urlEncodedSpace.redactedCount)

        val controlByteCred = Base64.Default.encode("user:\u0000pass".encodeToByteArray())
        val preservePhrases =
            listOf(
                "Basic plan",
                "Basic membership plan",
                "Basic Optional settings",
                "Basic plan: Rs. 199",
                "Basic !!notbase64!!",
                "Basic $controlByteCred",
            )
        for (phrase in preservePhrases) {
            val result = SecretScrubber.scrubOtpsAndSecrets(phrase)
            assertEquals(phrase, result.text, "Ordinary phrase modified: $phrase")
            assertEquals(0, result.redactedCount)
        }
    }

    @Test
    fun scrubHeadersRedactsSensitiveKeysCaseInsensitivelyAndScrubsRemainingValues() {
        val basicCred = Base64.Default.encode("alice:s3cret!".encodeToByteArray())
        val original =
            linkedMapOf(
                "Authorization" to "Bearer abcdefghijklmnopqrstuvwxyz",
                "Proxy-Authorization" to "Basic $basicCred",
                "Cookie" to "session=abc123",
                "Set-Cookie" to "sid=xyz; HttpOnly",
                "X-Api-Key" to "live_key_value",
                "x-auth-token" to "tok-123",
                "X-Session-Token" to "sess-456",
                "X-CSRF-Token" to "csrf-789",
                "X-Client-Secret" to "shh",
                "X-Password" to "hunter2",
                "X-Amz-Credential" to "aws-cred",
                "X-Custom-Session-Id" to "sid-999",
                "X-Request-Id" to "req-1",
                "Content-Type" to "application/json",
                "X-Note" to "Your OTP is 482913",
                "X-Upstream-Debug" to "Sent Basic $basicCred",
            )
        val snapshotBefore = original.toMap()

        val scrubbed = SecretScrubber.scrubHeaders(original)

        // Input map must never be mutated.
        assertEquals(snapshotBefore, original)

        val sensitiveKeys =
            listOf(
                "Authorization",
                "Proxy-Authorization",
                "Cookie",
                "Set-Cookie",
                "X-Api-Key",
                "x-auth-token",
                "X-Session-Token",
                "X-CSRF-Token",
                "X-Client-Secret",
                "X-Password",
                "X-Amz-Credential",
                "X-Custom-Session-Id",
            )
        for (key in sensitiveKeys) {
            assertEquals(SecretScrubber.REDACTED_PLACEHOLDER, scrubbed[key], "Expected $key redacted")
        }

        assertEquals("req-1", scrubbed["X-Request-Id"])
        assertEquals("application/json", scrubbed["Content-Type"])
        assertEquals("Your OTP is [REDACTED]", scrubbed["X-Note"])
        assertEquals("Sent Basic [REDACTED_TOKEN]", scrubbed["X-Upstream-Debug"])
        assertTrue(SecretScrubber.scrubHeaders(emptyMap()).isEmpty())
    }
}

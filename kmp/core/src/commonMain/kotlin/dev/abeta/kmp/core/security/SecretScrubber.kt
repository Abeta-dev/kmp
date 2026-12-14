package dev.abeta.kmp.core.security

/**
 * Result of scrubbing one-time codes and credentials from free-form text via [SecretScrubber].
 */
data class ScrubResult(
    val text: String,
    val redactedCount: Int,
)

/**
 * Pure multiplatform utility for scrubbing OTPs, verification codes, bearer tokens, and API keys
 * from free-form text while preserving currency amounts, ISO dates, and ordinary numbers.
 */
object SecretScrubber {
    const val REDACTED_PLACEHOLDER: String = "[REDACTED]"

    private const val OTP_KEYWORDS =
        "(?:otp|one[- ]?time(?:\\s+pass(?:word|code)|\\s+code)?|mpin|m-pin|tpin|" +
            "upi\\s+pin|atm\\s+pin|pin|passcode|verification\\s+code|security\\s+code|" +
            "auth(?:entication)?\\s+code|login\\s+code|confirmation\\s+code|2fa\\s+code)"

    private val BEARER_TOKEN_REGEX =
        Regex("(?i)(\\bBearer\\s+)([A-Za-z0-9._~+/=-]{20,})")

    private val API_KEY_REGEX =
        Regex(
            "\\b(?:sk-(?:proj-|ant-|live-|test-)?[A-Za-z0-9_-]{12,}|" +
                "sk_(?:live|test)_[A-Za-z0-9]{16,}|" +
                "AIza[0-9A-Za-z_-]{16,}|" +
                "gh[pousr]_[A-Za-z0-9]{16,})\\b",
        )

    private val GOOGLE_OTP_REGEX =
        Regex("\\bG-\\d{6}\\b")

    private val CVV_REGEX =
        Regex(
            "(?i)\\b((?:cvv|cvc)\\b(?:\\s+(?:is|code|number|no\\.?))?" +
                "\\s*(?:[:=\\-#]|\\bis\\b)?\\s*)(\\d{3,8})\\b(?![-/.,]\\d)",
        )

    private val DIRECT_OTP_AFTER_KEYWORD_REGEX =
        Regex(
            "(?i)\\b($OTP_KEYWORDS\\b(?:\\s+(?:is|code|number|no\\.?))?" +
                "\\s*(?:[:=\\-#]|\\bis\\b)?\\s*)(\\d{4,8})\\b(?![-/.,]\\d)",
        )

    private val CLAUSE_OTP_AFTER_KEYWORD_REGEX =
        Regex(
            "(?i)\\b($OTP_KEYWORDS\\b(?:[^.\\n\\[\\]]|\\.(?=\\s*\\d)){1,80}?" +
                "(?:\\bis\\b|[:=])\\s*)(\\d{4,8})\\b(?![-/.,]\\d)",
        )

    private val OTP_BEFORE_KEYWORD_REGEX =
        Regex("(?i)(^|[\\s(\\[\"'])(\\d{4,8})(\\s+(?:is\\s+(?:your|the|a)\\s+)?$OTP_KEYWORDS\\b)")

    private val CURRENCY_PREFIX_REGEX =
        Regex("(?i)(?:₹|\\$|€|£|\\b(?:rs\\.?|inr|usd|eur|gbp))\\s*$")

    /**
     * Redacts Google `G-XXXXXX` codes, context-anchored 4–8 digit OTP/MPIN/CVV/passcode/verification
     * codes, `Bearer` tokens (20+ chars), and common API keys (`sk-...`, `AIza...`, `ghp_...`) while
     * leaving currency amounts, dates, and ordinary numbers intact.
     */
    fun scrubOtpsAndSecrets(input: String): ScrubResult {
        if (input.isEmpty()) {
            return ScrubResult(text = input, redactedCount = 0)
        }

        var current = input
        var totalRedactions = 0

        val bearerResult = replaceCapturingPrefix(current, BEARER_TOKEN_REGEX)
        current = bearerResult.text
        totalRedactions += bearerResult.redactedCount

        val apiKeyResult = replaceWholeMatch(current, API_KEY_REGEX)
        current = apiKeyResult.text
        totalRedactions += apiKeyResult.redactedCount

        val googleOtpResult = replaceWholeMatch(current, GOOGLE_OTP_REGEX)
        current = googleOtpResult.text
        totalRedactions += googleOtpResult.redactedCount

        val cvvResult = replaceCapturingPrefix(current, CVV_REGEX)
        current = cvvResult.text
        totalRedactions += cvvResult.redactedCount

        val directOtpResult = replaceCapturingPrefix(current, DIRECT_OTP_AFTER_KEYWORD_REGEX)
        current = directOtpResult.text
        totalRedactions += directOtpResult.redactedCount

        val clauseOtpResult = replaceCapturingPrefix(current, CLAUSE_OTP_AFTER_KEYWORD_REGEX)
        current = clauseOtpResult.text
        totalRedactions += clauseOtpResult.redactedCount

        val leadingOtpResult = replaceLeadingOtp(current)
        current = leadingOtpResult.text
        totalRedactions += leadingOtpResult.redactedCount

        return ScrubResult(text = current, redactedCount = totalRedactions)
    }

    private fun replaceWholeMatch(
        input: String,
        regex: Regex,
    ): ScrubResult {
        var count = 0
        val replaced =
            regex.replace(input) {
                count++
                REDACTED_PLACEHOLDER
            }
        return ScrubResult(text = replaced, redactedCount = count)
    }

    private fun replaceCapturingPrefix(
        input: String,
        regex: Regex,
    ): ScrubResult {
        var count = 0
        val replaced =
            regex.replace(input) { match ->
                val prefix = match.groupValues[1]
                if (CURRENCY_PREFIX_REGEX.containsMatchIn(prefix)) {
                    match.value
                } else {
                    count++
                    "$prefix$REDACTED_PLACEHOLDER"
                }
            }
        return ScrubResult(text = replaced, redactedCount = count)
    }

    private fun replaceLeadingOtp(input: String): ScrubResult {
        var count = 0
        val replaced =
            OTP_BEFORE_KEYWORD_REGEX.replace(input) { match ->
                count++
                "${match.groupValues[1]}$REDACTED_PLACEHOLDER${match.groupValues[LEADING_OTP_SUFFIX_GROUP]}"
            }
        return ScrubResult(text = replaced, redactedCount = count)
    }

    private const val LEADING_OTP_SUFFIX_GROUP = 3
}

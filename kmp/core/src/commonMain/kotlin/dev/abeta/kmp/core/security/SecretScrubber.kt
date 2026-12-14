package dev.abeta.kmp.core.security

/**
 * Result of scrubbing one-time codes and credentials from free-form text via [SecretScrubber].
 */
data class ScrubResult(
    val text: String,
    val redactedCount: Int,
)

/**
 * Pure multiplatform utility for scrubbing OTPs, verification codes, bearer tokens, JWTs, and API
 * keys from free-form text while preserving currency amounts, ISO dates, and ordinary numbers.
 */
object SecretScrubber {
    const val REDACTED_PLACEHOLDER: String = "[REDACTED]"

    private const val OTP_KEYWORDS =
        "(?:otp|one[- ]?time(?:\\s+pass(?:word|code)|\\s+code)?|mpin|m-pin|tpin|" +
            "upi\\s+pin|atm\\s+pin|pin|passcode|verification\\s+code|security\\s+code|" +
            "auth(?:entication)?\\s+code|login\\s+code|confirmation\\s+code|2fa\\s+code)"

    private val BEARER_TOKEN_REGEX =
        Regex(
            "(\\bBearer(?:\\s+|%20))((?:[A-Za-z0-9._~+/=-]|%[0-9A-Fa-f]{2}){20,})",
            RegexOption.IGNORE_CASE,
        )

    private val JWT_REGEX =
        Regex("\\beyJ[A-Za-z0-9_-]{6,}\\.eyJ[A-Za-z0-9_-]{6,}\\.[A-Za-z0-9_-]{8,}(?![A-Za-z0-9_-])")

    private val API_KEY_REGEX =
        Regex(
            "\\b(?:sk-(?:proj-|ant-|live-|test-)?[A-Za-z0-9_-]{12,}|" +
                "sk_(?:live|test)_[A-Za-z0-9]{16,}|" +
                "AIza[0-9A-Za-z_-]{16,}|" +
                "gh[pousr]_[A-Za-z0-9]{16,}|" +
                "github_pat_[A-Za-z0-9_]{20,})(?![A-Za-z0-9_-])",
        )

    private val GOOGLE_OTP_REGEX =
        Regex("\\bG-\\d{6}\\b")

    private val CVV_REGEX =
        Regex(
            "\\b((?:cvv|cvc)\\b(?:\\s+(?:is|code|number|no\\.?))?[\"']?" +
                "(?:\\s*[:=\\-#]\\s*|\\s+is\\s+|\\s+)[\"']?)(\\d{3,8})\\b(?![-/.,]\\d)",
            RegexOption.IGNORE_CASE,
        )

    private val DIRECT_OTP_AFTER_KEYWORD_REGEX =
        Regex(
            "\\b($OTP_KEYWORDS\\b(?:\\s+(?:is|code|number|no\\.?))?[\"']?" +
                "(?:\\s*[:=\\-#]\\s*|\\s+is\\s+|\\s+)[\"']?)(\\d{4,8})\\b(?![-/.,]\\d)",
            RegexOption.IGNORE_CASE,
        )

    private val CLAUSE_OTP_AFTER_KEYWORD_REGEX =
        Regex(
            "\\b($OTP_KEYWORDS\\b(?:[^.\\n\\[\\]]|\\.(?=\\s*\\d)){1,80}?" +
                "(?:\\bis\\b|[:=])\\s*[\"']?)(\\d{4,8})\\b(?![-/.,]\\d)",
            RegexOption.IGNORE_CASE,
        )

    private val OTP_BEFORE_KEYWORD_REGEX =
        Regex(
            "(^|[\\s(\\[\"'])(\\d{4,8})([\"']?\\s+(?:is\\s+(?:your|the|a)\\s+)?$OTP_KEYWORDS\\b)",
            RegexOption.IGNORE_CASE,
        )

    private val CURRENCY_PREFIX_REGEX =
        Regex("(?:₹|\\$|€|£|\\b(?:rs\\.?|inr|usd|eur|gbp))\\s*$", RegexOption.IGNORE_CASE)

    private val WHOLE_MATCH_RULES: List<Regex> =
        listOf(JWT_REGEX, API_KEY_REGEX, GOOGLE_OTP_REGEX)

    private val PREFIX_CAPTURE_RULES: List<Regex> =
        listOf(CVV_REGEX, DIRECT_OTP_AFTER_KEYWORD_REGEX, CLAUSE_OTP_AFTER_KEYWORD_REGEX)

    /**
     * Redacts Google `G-XXXXXX` codes, context-anchored 4–8 digit OTP/MPIN/CVV/passcode/verification
     * codes (including JSON/quoted values), `Bearer` tokens (20+ chars, raw or URL-encoded),
     * standalone JWTs (`eyJ...`), and common API keys (`sk-...`, `AIza...`, `ghp_...`, `github_pat_...`)
     * while leaving currency amounts, dates, and ordinary numbers intact.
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

        for (rule in WHOLE_MATCH_RULES) {
            val result = replaceWholeMatch(current, rule)
            current = result.text
            totalRedactions += result.redactedCount
        }

        for (rule in PREFIX_CAPTURE_RULES) {
            val result = replaceCapturingPrefix(current, rule)
            current = result.text
            totalRedactions += result.redactedCount
        }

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
                if (hasCurrencyPrefixBefore(input, match.range.first)) {
                    match.value
                } else {
                    count++
                    "${match.groupValues[1]}$REDACTED_PLACEHOLDER${match.groupValues[LEADING_OTP_SUFFIX_GROUP]}"
                }
            }
        return ScrubResult(text = replaced, redactedCount = count)
    }

    private fun hasCurrencyPrefixBefore(
        input: String,
        matchStart: Int,
    ): Boolean {
        var end = matchStart
        while (end > 0 && input[end - 1].isWhitespace()) {
            end--
        }
        if (end == 0) {
            return false
        }
        val start = (end - CURRENCY_LOOKBACK_WINDOW).coerceAtLeast(0)
        return CURRENCY_PREFIX_REGEX.containsMatchIn(input.substring(start, end))
    }

    private const val LEADING_OTP_SUFFIX_GROUP = 3
    private const val CURRENCY_LOOKBACK_WINDOW = 8
}

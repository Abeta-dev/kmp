package dev.abeta.kmp.core.security

import kotlin.io.encoding.Base64

/**
 * Result of scrubbing one-time codes and credentials from free-form text via [SecretScrubber].
 */
data class ScrubResult(
    val text: String,
    val redactedCount: Int,
)

/**
 * Pure multiplatform utility for scrubbing OTPs, verification codes, bearer/basic tokens, JWTs,
 * API keys, and sensitive HTTP headers while preserving currency amounts, ISO dates, and ordinary
 * numbers.
 */
object SecretScrubber {
    const val REDACTED_PLACEHOLDER: String = "[REDACTED]"
    const val REDACTED_BASIC_PLACEHOLDER: String = "Basic [REDACTED_TOKEN]"

    private const val OTP_KEYWORDS =
        "(?:otp|one[- ]?time(?:\\s+pass(?:word|code)|\\s+code)?|mpin|m-pin|tpin|" +
            "upi\\s+pin|atm\\s+pin|pin|passcode|verification\\s+code|security\\s+code|" +
            "auth(?:entication)?\\s+code|login\\s+code|confirmation\\s+code|2fa\\s+code)"

    private val BEARER_TOKEN_REGEX =
        Regex(
            "(\\bBearer(?:\\s+|%20))((?:[A-Za-z0-9._~+/=-]|%[0-9A-Fa-f]{2}){20,})",
            RegexOption.IGNORE_CASE,
        )

    private val BASIC_AUTH_REGEX =
        Regex(
            "\\bBasic(?:[ \\t]+|%20)" +
                "((?:[A-Za-z0-9+/]|%2[BbFf]){2,}(?:={0,2}|(?:%3[Dd]){0,2}))" +
                "(?![A-Za-z0-9+/=]|%2[BbFf]|%3[Dd])",
            RegexOption.IGNORE_CASE,
        )

    private val URL_CREDENTIALS_REGEX =
        Regex(
            "\\b(https?://[^/\\s:@]+:)[^/\\s@\\[\\]]+(?=@)",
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

    private val SENSITIVE_HEADER_KEY_FRAGMENTS: List<String> =
        listOf(
            "authorization",
            "cookie",
            "api-key",
            "api_key",
            "apikey",
            "token",
            "secret",
            "password",
            "passwd",
            "passcode",
            "credential",
            "session",
            "private-key",
            "private_key",
            "privatekey",
        )

    private val SENSITIVE_HEADER_TOKENS: Set<String> =
        setOf(
            "otp",
            "cvv",
            "cvc",
            "mpin",
        )

    private val NON_PRINTABLE_CATEGORIES: Set<CharCategory> =
        setOf(
            CharCategory.CONTROL,
            CharCategory.FORMAT,
            CharCategory.LINE_SEPARATOR,
            CharCategory.PARAGRAPH_SEPARATOR,
            CharCategory.PRIVATE_USE,
            CharCategory.UNASSIGNED,
        )

    private val RAW_STD_BASE64: Base64 = Base64.Default.withPadding(Base64.PaddingOption.ABSENT)

    /**
     * Redacts Google `G-XXXXXX` codes, context-anchored 4–8 digit OTP/MPIN/CVV/passcode/verification
     * codes (including JSON/quoted values), `Bearer` tokens (20+ chars, raw or URL-encoded), HTTP
     * `Basic` credentials (valid Base64-encoded printable UTF-8 `user:password` pairs ->
     * `Basic [REDACTED_TOKEN]`), standalone JWTs (`eyJ...`), and common API keys (`sk-...`,
     * `AIza...`, `ghp_...`, `github_pat_...`) while leaving currency amounts, dates, ordinary
     * phrases (such as `"Basic plan"`), and plain numbers intact.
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

        val basicResult = replaceBasicAuth(current)
        current = basicResult.text
        totalRedactions += basicResult.redactedCount

        val urlCredResult = replaceCapturingPrefix(current, URL_CREDENTIALS_REGEX)
        current = urlCredResult.text
        totalRedactions += urlCredResult.redactedCount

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

    /**
     * Returns a copy of [headers] with sensitive HTTP header keys (matched case-insensitively
     * against authorization, cookie, token, secret, password, credential, session, and API-key
     * names) replaced by [REDACTED_PLACEHOLDER] and all remaining header values scrubbed via
     * [scrubOtpsAndSecrets].
     *
     * The input [headers] map is never mutated.
     */
    fun scrubHeaders(headers: Map<String, String>): Map<String, String> =
        headers.mapValues { (key, value) ->
            if (isSensitiveHeaderName(key)) {
                REDACTED_PLACEHOLDER
            } else {
                scrubOtpsAndSecrets(value).text
            }
        }

    private fun isSensitiveHeaderName(key: String): Boolean {
        val normalized = key.trim().lowercase()
        return normalized.isNotEmpty() &&
            (
                SENSITIVE_HEADER_KEY_FRAGMENTS.any { fragment -> normalized.contains(fragment) } ||
                    SensitiveDataRedactor.tokenizeKey(key).any { token -> token in SENSITIVE_HEADER_TOKENS }
            )
    }

    private fun replaceBasicAuth(input: String): ScrubResult {
        var count = 0
        val replaced =
            BASIC_AUTH_REGEX.replace(input) { match ->
                val raw = match.groupValues[1]
                val normalized =
                    if ('%' !in raw) {
                        raw
                    } else {
                        raw
                            .replace("%2B", "+", ignoreCase = true)
                            .replace("%2F", "/", ignoreCase = true)
                            .replace("%3D", "=", ignoreCase = true)
                    }
                if (normalized.length >= MIN_BASIC_AUTH_TOKEN_LEN && isBasicAuthPayload(normalized.trimEnd('='))) {
                    count++
                    REDACTED_BASIC_PLACEHOLDER
                } else {
                    match.value
                }
            }
        return ScrubResult(text = replaced, redactedCount = count)
    }

    private fun isBasicAuthPayload(rawUnpaddedBase64: String): Boolean {
        val text =
            runCatching {
                RAW_STD_BASE64.decode(rawUnpaddedBase64).decodeToString(throwOnInvalidSequence = true)
            }.getOrNull()
        return text != null && ':' in text && text.all(::isPrintableBasicAuthChar)
    }

    private fun isPrintableBasicAuthChar(ch: Char): Boolean =
        ch.code >= ASCII_PRINTABLE_MIN &&
            ch.code != ASCII_DEL &&
            !ch.isISOControl() &&
            ch.category !in NON_PRINTABLE_CATEGORIES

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
    private const val MIN_BASIC_AUTH_TOKEN_LEN = 4
    private const val ASCII_PRINTABLE_MIN = 0x20
    private const val ASCII_DEL = 0x7F
}

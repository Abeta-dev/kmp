package dev.abeta.kmp.network.auth

/**
 * Request fields covered by the host-covering [HmacRequestSigner.CANONICAL_REQUEST_VERSION]
 * (`HMACAUTH-SHA256-HOST-V1`) signature, byte-compatible with `go-libs` `hmacauth.CanonicalRequest`:
 *
 * ```
 * HMACAUTH-SHA256-HOST-V1
 * METHOD
 * HOST
 * PATH
 * CANONICAL_QUERY
 * SIGNED_HEADER_NAMES
 * name1:count1
 * value1_1
 * ...
 * TIMESTAMP
 * NONCE
 * SHA256_HEX(body)
 * ```
 *
 * @property method HTTP method; trimmed and upper-cased when it contains lowercase or non-ASCII characters.
 * @property host Request host (optionally with port); lower-cased, trailing dot and empty port removed.
 * @property path URL-escaped request path exactly as sent on the wire (e.g. `/api/v1/sync`).
 * @property timestamp Unix epoch seconds as a decimal string (checked against the replay window on verify).
 * @property nonce Unique per-request value; servers must also reject reused nonces inside the window.
 * @property body Raw request body bytes (empty for bodiless requests).
 * @property rawQuery Raw query string without `?`; parameters are sorted by key and re-encoded.
 * @property headers Request headers; looked up case-insensitively for [signedHeaders].
 * @property signedHeaders Header names to cover; lower-cased, sorted, and de-duplicated. Absent headers are
 * still bound as `name:0`, so stripping a signed header invalidates the signature.
 */
class HmacCanonicalRequest(
    val method: String,
    val host: String,
    val path: String,
    val timestamp: String,
    val nonce: String,
    val body: ByteArray = ByteArray(0),
    val rawQuery: String = "",
    val headers: Map<String, List<String>> = emptyMap(),
    val signedHeaders: List<String> = emptyList(),
)

/** Canonicalization helpers mirroring `go-libs` `hmacauth` (`CanonicalHost`, `CanonicalQuery`, header framing). */
@Suppress("MagicNumber", "TooManyFunctions", "ReturnCount")
internal object HmacCanonicalizer {
    private const val HEX_UPPER = "0123456789ABCDEF"
    private const val TOKEN_SYMBOLS = "!#$%&'*+-.^_`|~"
    private const val UNRESERVED_SYMBOLS = "-_.~"
    private const val INVALID_HOST_SYMBOLS = "/?#@"
    private const val BYTE_MASK = 0xFF
    private const val SPACE_CODE = 0x20
    private const val DEL_CODE = 0x7F
    private const val NON_ASCII_START = 0x80

    /** Returns the canonical payload, or `null` when any field is invalid (Go returns an empty signature). */
    fun canonicalPayload(
        request: HmacCanonicalRequest,
        version: String,
        bodySha256Hex: (ByteArray) -> String,
    ): String? {
        val signed = prepareSignedHeaders(request.signedHeaders) ?: return null
        val headerValues = signed.associateWith { name -> headerValues(request.headers, name) }
        val fields =
            listOf(request.method, request.host, request.path, request.rawQuery, request.timestamp, request.nonce)
        val invalid = fields.any(::hasControl) || headerValues.values.any { values -> values.any(::hasControl) }
        val host = canonicalHost(request.host)
        if (invalid || !isValidCanonicalHost(host)) return null
        return buildString {
            appendLine(version)
            appendLine(normalizedMethod(request.method))
            appendLine(host)
            appendLine(request.path)
            appendLine(canonicalQuery(request.rawQuery))
            appendLine(signed.joinToString(";"))
            for (name in signed) {
                val values = headerValues.getValue(name)
                append(name).append(':').append(values.size).append('\n')
                values.forEach { value -> append(value.trim(' ', '\t')).append('\n') }
            }
            appendLine(request.timestamp)
            appendLine(request.nonce)
            append(bodySha256Hex(request.body))
        }
    }

    fun canonicalHost(host: String): String {
        val lowered = host.trim(' ', '\t').lowercase()
        val colon = lowered.lastIndexOf(':')
        val hasPort = colon >= 0 && ']' !in lowered.substring(colon)
        val name = if (hasPort) lowered.substring(0, colon) else lowered
        val port = if (hasPort) lowered.substring(colon).takeIf { it != ":" }.orEmpty() else ""
        return name.removeSuffix(".") + port
    }

    fun isValidCanonicalHost(host: String): Boolean =
        host.isNotEmpty() &&
            host[0] != ':' &&
            host.none { it.code <= SPACE_CODE || it.code == DEL_CODE || it in INVALID_HOST_SYMBOLS }

    fun normalizedMethod(method: String): String {
        val trimmed = method.trim()
        val needsUpper = trimmed.any { it in 'a'..'z' || it.code >= NON_ASCII_START }
        return if (needsUpper) buildString { trimmed.forEach { append(it.uppercaseChar()) } } else trimmed
    }

    /** Go `url.ParseQuery(raw).Encode()`; returns [rawQuery] unchanged when it cannot be parsed. */
    fun canonicalQuery(rawQuery: String): String {
        if (rawQuery.isEmpty()) return ""
        val pairs = ArrayList<Pair<ByteArray, ByteArray>>()
        for (segment in rawQuery.split('&')) {
            if (';' in segment) return rawQuery
            if (segment.isEmpty()) continue
            val separator = segment.indexOf('=')
            val rawKey = if (separator >= 0) segment.substring(0, separator) else segment
            val rawValue = if (separator >= 0) segment.substring(separator + 1) else ""
            val key = queryUnescape(rawKey) ?: return rawQuery
            val value = queryUnescape(rawValue) ?: return rawQuery
            pairs += key to value
        }
        return pairs
            .sortedWith { left, right -> compareUnsigned(left.first, right.first) }
            .joinToString("&") { (key, value) -> queryEscape(key) + "=" + queryEscape(value) }
    }

    private fun prepareSignedHeaders(names: List<String>): List<String>? {
        val normalized = names.map { it.trim(' ', '\t').lowercase() }
        if (normalized.any { !isValidHeaderToken(it) }) return null
        return normalized.distinct().sorted()
    }

    private fun isValidHeaderToken(name: String): Boolean =
        name.isNotEmpty() && name.all { it in 'a'..'z' || it in '0'..'9' || it in TOKEN_SYMBOLS }

    private fun headerValues(
        headers: Map<String, List<String>>,
        lowerName: String,
    ): List<String> = headers.entries.filter { it.key.equals(lowerName, ignoreCase = true) }.flatMap { it.value }

    private fun hasControl(value: String): Boolean = value.any { it == '\n' || it == '\r' || it == '\u0000' }

    private fun queryUnescape(value: String): ByteArray? {
        val source = value.encodeToByteArray()
        val out = ByteArray(source.size)
        var size = 0
        var index = 0
        while (index < source.size) {
            when (val byte = source[index]) {
                '%'.code.toByte() -> {
                    if (index + 2 >= source.size) return null
                    val high = hexValue(source[index + 1]) ?: return null
                    val low = hexValue(source[index + 2]) ?: return null
                    out[size++] = ((high shl 4) or low).toByte()
                    index += 3
                }

                '+'.code.toByte() -> {
                    out[size++] = ' '.code.toByte()
                    index++
                }

                else -> {
                    out[size++] = byte
                    index++
                }
            }
        }
        return out.copyOf(size)
    }

    private fun hexValue(byte: Byte): Int? =
        when (val char = byte.toInt().toChar()) {
            in '0'..'9' -> char - '0'
            in 'a'..'f' -> char - 'a' + 10
            in 'A'..'F' -> char - 'A' + 10
            else -> null
        }

    private fun queryEscape(bytes: ByteArray): String =
        buildString {
            for (byte in bytes) {
                val code = byte.toInt() and BYTE_MASK
                val char = code.toChar()
                when {
                    char.isUnreservedAscii() -> append(char)
                    char == ' ' -> append('+')
                    else -> append('%').append(HEX_UPPER[code ushr 4]).append(HEX_UPPER[code and 0x0F])
                }
            }
        }

    private fun Char.isUnreservedAscii(): Boolean =
        when (this) {
            in 'a'..'z', in 'A'..'Z', in '0'..'9' -> true
            else -> this in UNRESERVED_SYMBOLS
        }

    private fun compareUnsigned(
        left: ByteArray,
        right: ByteArray,
    ): Int {
        val shared = minOf(left.size, right.size)
        for (index in 0 until shared) {
            val diff = (left[index].toInt() and BYTE_MASK) - (right[index].toInt() and BYTE_MASK)
            if (diff != 0) return diff
        }
        return left.size - right.size
    }
}

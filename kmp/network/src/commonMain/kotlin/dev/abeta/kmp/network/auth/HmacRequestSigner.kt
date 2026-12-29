@file:Suppress("MagicNumber")

package dev.abeta.kmp.network.auth

/**
 * Pure Kotlin Multiplatform FIPS 180-4 SHA-256 and RFC 2104 HMAC-SHA256 request signer.
 *
 * Uses zero platform crypto APIs so request signatures execute identically across Android, JVM,
 * iOS, macOS, watchOS, and WasmJS.
 *
 * The default scheme is [signCanonicalRequest] / [verifyCanonicalRequest]
 * ([CANONICAL_REQUEST_VERSION] = `HMACAUTH-SHA256-HOST-V1`), byte-compatible with `go-libs` `hmacauth`:
 * it binds the host, canonical query, chosen headers, timestamp, nonce, and body, and verification
 * enforces a timestamp replay window. The legacy path-only [signRequest] / [verifyRequest] remain for
 * existing servers but are deprecated.
 */
@Suppress("TooManyFunctions")
object HmacRequestSigner {
    /** Version line prefixing the host-covering canonical payload (matches `go-libs` `hmacauth`). */
    const val CANONICAL_REQUEST_VERSION: String = "HMACAUTH-SHA256-HOST-V1"

    /** Default replay window: maximum allowed |now - timestamp| in seconds (matches `hmacauth.DefaultMaxClockSkew`). */
    const val DEFAULT_MAX_CLOCK_SKEW_SECONDS: Long = 300L

    private const val BLOCK_SIZE_BYTES = 64
    private const val DIGEST_SIZE_BYTES = 32
    private const val BYTE_MASK = 0xFF
    private const val HEX_MASK = 0x0F
    private const val IPAD_BYTE = 0x36
    private const val OPAD_BYTE = 0x5C
    private const val HEX_DIGITS = "0123456789abcdef"

    private val INITIAL_HASH =
        intArrayOf(
            0x6a09e667,
            0xbb67ae85.toInt(),
            0x3c6ef372,
            0xa54ff53a.toInt(),
            0x510e527f,
            0x9b05688c.toInt(),
            0x1f83d9ab,
            0x5be0cd19,
        )

    private val ROUND_CONSTANTS =
        intArrayOf(
            0x428a2f98,
            0x71374491,
            0xb5c0fbcf.toInt(),
            0xe9b5dba5.toInt(),
            0x3956c25b,
            0x59f111f1,
            0x923f82a4.toInt(),
            0xab1c5ed5.toInt(),
            0xd807aa98.toInt(),
            0x12835b01,
            0x243185be,
            0x550c7dc3,
            0x72be5d74,
            0x80deb1fe.toInt(),
            0x9bdc06a7.toInt(),
            0xc19bf174.toInt(),
            0xe49b69c1.toInt(),
            0xefbe4786.toInt(),
            0x0fc19dc6,
            0x240ca1cc,
            0x2de92c6f,
            0x4a7484aa,
            0x5cb0a9dc,
            0x76f988da,
            0x983e5152.toInt(),
            0xa831c66d.toInt(),
            0xb00327c8.toInt(),
            0xbf597fc7.toInt(),
            0xc6e00bf3.toInt(),
            0xd5a79147.toInt(),
            0x06ca6351,
            0x14292967,
            0x27b70a85,
            0x2e1b2138,
            0x4d2c6dfc,
            0x53380d13,
            0x650a7354,
            0x766a0abb,
            0x81c2c92e.toInt(),
            0x92722c85.toInt(),
            0xa2bfe8a1.toInt(),
            0xa81a664b.toInt(),
            0xc24b8b70.toInt(),
            0xc76c51a3.toInt(),
            0xd192e819.toInt(),
            0xd6990624.toInt(),
            0xf40e3585.toInt(),
            0x106aa070,
            0x19a4c116,
            0x1e376c08,
            0x2748774c,
            0x34b0bcb5,
            0x391c0cb3,
            0x4ed8aa4a,
            0x5b9cca4f,
            0x682e6ff3,
            0x748f82ee,
            0x78a5636f,
            0x84c87814.toInt(),
            0x8cc70208.toInt(),
            0x90befffa.toInt(),
            0xa4506ceb.toInt(),
            0xbef9a3f7.toInt(),
            0xc67178f2.toInt(),
        )

    /** Computes the lowercase hexadecimal FIPS 180-4 SHA-256 digest of [data]. */
    fun sha256Hex(data: ByteArray): String = toHex(sha256Bytes(data))

    /** Computes the lowercase hexadecimal RFC 2104 HMAC-SHA256 tag for [message] using [secret]. */
    fun hmacSha256Hex(
        secret: ByteArray,
        message: ByteArray,
    ): String {
        val keyBlock = ByteArray(BLOCK_SIZE_BYTES)
        val normalizedKey = if (secret.size > BLOCK_SIZE_BYTES) sha256Bytes(secret) else secret
        normalizedKey.copyInto(keyBlock)

        val innerInput = ByteArray(BLOCK_SIZE_BYTES + message.size)
        val outerKeyPad = ByteArray(BLOCK_SIZE_BYTES + DIGEST_SIZE_BYTES)
        for (i in 0 until BLOCK_SIZE_BYTES) {
            val kb = keyBlock[i].toInt() and BYTE_MASK
            innerInput[i] = (kb xor IPAD_BYTE).toByte()
            outerKeyPad[i] = (kb xor OPAD_BYTE).toByte()
        }
        message.copyInto(destination = innerInput, destinationOffset = BLOCK_SIZE_BYTES)
        val innerHash = sha256Bytes(innerInput)
        innerHash.copyInto(destination = outerKeyPad, destinationOffset = BLOCK_SIZE_BYTES)
        return toHex(sha256Bytes(outerKeyPad))
    }

    /**
     * Signs [request] with the host-covering [CANONICAL_REQUEST_VERSION] scheme and returns the lowercase
     * hex HMAC-SHA256 signature. Send it with the request's timestamp and nonce headers (go-libs defaults:
     * `X-Signature`, `X-Timestamp`, `X-Nonce`), and sign every header listed in
     * [HmacCanonicalRequest.signedHeaders] with the values actually sent.
     *
     * @throws IllegalArgumentException when [secret] is empty, the host is empty or malformed, a signed
     * header name is not a valid token, or any field contains CR, LF, or NUL.
     */
    fun signCanonicalRequest(
        secret: String,
        request: HmacCanonicalRequest,
    ): String {
        require(secret.isNotEmpty()) { "HMAC secret must not be empty." }
        val canonical =
            requireNotNull(HmacCanonicalizer.canonicalPayload(request, CANONICAL_REQUEST_VERSION, ::sha256Hex)) {
                "Request has an empty/malformed host, an invalid signed header name, or CR/LF/NUL in a field."
            }
        return hmacSha256Hex(secret.encodeToByteArray(), canonical.encodeToByteArray())
    }

    /**
     * Verifies [providedSignatureHex] for [request] under the [CANONICAL_REQUEST_VERSION] scheme in constant
     * time, and rejects requests whose [HmacCanonicalRequest.timestamp] (Unix epoch seconds) is more than
     * [maxClockSkewSeconds] away from [nowEpochSeconds]. Servers must additionally reject reused nonces
     * inside the window (as `go-libs` `hmacauth.NonceStore` does) to fully prevent replay.
     *
     * Empty secrets, malformed signatures or timestamps, and invalid canonical fields return `false`.
     */
    fun verifyCanonicalRequest(
        secret: String,
        request: HmacCanonicalRequest,
        providedSignatureHex: String,
        nowEpochSeconds: Long,
        maxClockSkewSeconds: Long = DEFAULT_MAX_CLOCK_SKEW_SECONDS,
    ): Boolean {
        require(maxClockSkewSeconds > 0L) { "maxClockSkewSeconds must be positive." }
        val normalized = providedSignatureHex.trim().lowercase()
        val canonical =
            if (secret.isEmpty() || !isHexDigest(normalized) ||
                !isWithinClockSkew(request.timestamp, nowEpochSeconds, maxClockSkewSeconds)
            ) {
                null
            } else {
                HmacCanonicalizer.canonicalPayload(request, CANONICAL_REQUEST_VERSION, ::sha256Hex)
            }
        return canonical != null &&
            constantTimeEquals(hmacSha256Hex(secret.encodeToByteArray(), canonical.encodeToByteArray()), normalized)
    }

    private fun isHexDigest(value: String): Boolean =
        value.length == DIGEST_SIZE_BYTES * 2 && value.all { it in '0'..'9' || it in 'a'..'f' }

    private fun isWithinClockSkew(
        timestamp: String,
        nowEpochSeconds: Long,
        maxClockSkewSeconds: Long,
    ): Boolean {
        val signedAt = timestamp.toLongOrNull() ?: return false
        val delta = if (nowEpochSeconds >= signedAt) nowEpochSeconds - signedAt else signedAt - nowEpochSeconds
        return delta in 0L..maxClockSkewSeconds
    }

    /**
     * Signs an HTTP request using the legacy path-only canonical payload:
     * `METHOD\nPATH\nTIMESTAMP\nNONCE\nSHA256_HEX(body)`.
     *
     * This scheme does not bind the host, query, or headers and has no replay window; prefer
     * [signCanonicalRequest]. Rejects CR/LF line breaks in [method], [path], [timestamp], or [nonce]
     * to prevent canonical delimiter smuggling across request components.
     */
    @Deprecated(
        message =
            "Legacy path-only scheme without host, query, header, or replay-window coverage. " +
                "Use signCanonicalRequest (HMACAUTH-SHA256-HOST-V1).",
    )
    @Suppress("LongParameterList")
    fun signRequest(
        secret: String,
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: ByteArray,
    ): String {
        require(!containsLineBreak(method)) { "HTTP method must not contain line breaks." }
        require(!containsLineBreak(path)) { "Request path must not contain line breaks." }
        require(!containsLineBreak(timestamp)) { "Timestamp must not contain line breaks." }
        require(!containsLineBreak(nonce)) { "Nonce must not contain line breaks." }
        val canonical =
            buildString {
                append(method.trim().uppercase())
                append('\n')
                append(path)
                append('\n')
                append(timestamp)
                append('\n')
                append(nonce)
                append('\n')
                append(sha256Hex(body))
            }
        return hmacSha256Hex(secret.encodeToByteArray(), canonical.encodeToByteArray())
    }

    /**
     * Verifies [providedSignatureHex] against the canonical HMAC-SHA256 signature for the request
     * using [constantTimeEquals].
     *
     * Empty secrets, blank signatures, malformed non-64-character hex inputs, and CR/LF line breaks
     * in request components always return `false`. Legacy path-only scheme; prefer [verifyCanonicalRequest].
     */
    @Deprecated(
        message =
            "Legacy path-only scheme without host, query, header, or replay-window coverage. " +
                "Use verifyCanonicalRequest (HMACAUTH-SHA256-HOST-V1).",
    )
    @Suppress("LongParameterList")
    fun verifyRequest(
        secret: String,
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: ByteArray,
        providedSignatureHex: String,
    ): Boolean {
        val normalized = providedSignatureHex.trim().lowercase()
        val expectedHexLength = DIGEST_SIZE_BYTES * 2
        val hasSmuggledLineBreak =
            containsLineBreak(method) ||
                containsLineBreak(path) ||
                containsLineBreak(timestamp) ||
                containsLineBreak(nonce)
        val isValidInput =
            secret.isNotEmpty() &&
                !hasSmuggledLineBreak &&
                normalized.length == expectedHexLength &&
                normalized.all { it in '0'..'9' || it in 'a'..'f' }
        return if (!isValidInput) {
            false
        } else {
            @Suppress("DEPRECATION")
            val expected =
                signRequest(
                    secret = secret,
                    method = method,
                    path = path,
                    timestamp = timestamp,
                    nonce = nonce,
                    body = body,
                )
            constantTimeEquals(expected, normalized)
        }
    }

    /**
     * Compares two strings in constant time over their UTF-8 byte representations to avoid
     * timing side channels when verifying MAC signatures.
     */
    fun constantTimeEquals(
        a: String,
        b: String,
    ): Boolean {
        val leftBytes = a.encodeToByteArray()
        val rightBytes = b.encodeToByteArray()
        var diff = leftBytes.size xor rightBytes.size
        val maxLen = maxOf(leftBytes.size, rightBytes.size)
        for (index in 0 until maxLen) {
            val left = if (index < leftBytes.size) leftBytes[index].toInt() and BYTE_MASK else 0
            val right = if (index < rightBytes.size) rightBytes[index].toInt() and BYTE_MASK else 0
            diff = diff or (left xor right)
        }
        return diff == 0
    }

    private fun sha256Bytes(data: ByteArray): ByteArray {
        val padded = padSha256(data)
        val state = INITIAL_HASH.copyOf()
        val schedule = IntArray(64)
        var offset = 0
        while (offset < padded.size) {
            expandSchedule(padded, offset, schedule)
            compressBlock(state, schedule)
            offset += BLOCK_SIZE_BYTES
        }
        return stateToBytes(state)
    }

    private fun padSha256(data: ByteArray): ByteArray {
        val paddedLength = ((data.size + 9 + BLOCK_SIZE_BYTES - 1) / BLOCK_SIZE_BYTES) * BLOCK_SIZE_BYTES
        val padded = ByteArray(paddedLength)
        data.copyInto(padded)
        padded[data.size] = 0x80.toByte()
        val bitLength = data.size.toLong() * 8L
        for (i in 0 until 8) {
            padded[paddedLength - 1 - i] = ((bitLength ushr (i * 8)) and 0xFFL).toByte()
        }
        return padded
    }

    private fun expandSchedule(
        padded: ByteArray,
        offset: Int,
        schedule: IntArray,
    ) {
        for (i in 0 until 16) {
            val base = offset + (i * 4)
            schedule[i] =
                ((padded[base].toInt() and BYTE_MASK) shl 24) or
                ((padded[base + 1].toInt() and BYTE_MASK) shl 16) or
                ((padded[base + 2].toInt() and BYTE_MASK) shl 8) or
                (padded[base + 3].toInt() and BYTE_MASK)
        }
        for (i in 16 until 64) {
            val prev15 = schedule[i - 15]
            val prev2 = schedule[i - 2]
            val s0 = prev15.rotateRight(7) xor prev15.rotateRight(18) xor (prev15 ushr 3)
            val s1 = prev2.rotateRight(17) xor prev2.rotateRight(19) xor (prev2 ushr 10)
            schedule[i] = schedule[i - 16] + s0 + schedule[i - 7] + s1
        }
    }

    private fun compressBlock(
        state: IntArray,
        schedule: IntArray,
    ) {
        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]

        for (i in 0 until 64) {
            val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val ch = (e and f) xor (e.inv() and g)
            val temp1 = h + s1 + ch + ROUND_CONSTANTS[i] + schedule[i]
            val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val maj = (a and b) xor (a and c) xor (b and c)
            val temp2 = s0 + maj

            h = g
            g = f
            f = e
            e = d + temp1
            d = c
            c = b
            b = a
            a = temp1 + temp2
        }

        state[0] += a
        state[1] += b
        state[2] += c
        state[3] += d
        state[4] += e
        state[5] += f
        state[6] += g
        state[7] += h
    }

    private fun stateToBytes(state: IntArray): ByteArray {
        val out = ByteArray(DIGEST_SIZE_BYTES)
        for (i in state.indices) {
            val word = state[i]
            val base = i * 4
            out[base] = (word ushr 24).toByte()
            out[base + 1] = (word ushr 16).toByte()
            out[base + 2] = (word ushr 8).toByte()
            out[base + 3] = word.toByte()
        }
        return out
    }

    private fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and BYTE_MASK
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and HEX_MASK]
        }
        return chars.concatToString()
    }
}

private fun containsLineBreak(value: String): Boolean = value.any { it == '\n' || it == '\r' }

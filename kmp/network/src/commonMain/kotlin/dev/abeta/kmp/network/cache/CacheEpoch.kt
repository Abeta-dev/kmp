package dev.abeta.kmp.network.cache

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val CACHE_EPOCH_HEADER_NAME = "X-Cache-Epoch"
private const val GLOBAL_PREFIX = "g:"
private const val USER_SEPARATOR = ":u:"
private const val MAX_LONG_DIGITS = 19
private const val MAX_FORMATTED_HEADER_LEN = 43

/** Canonical HTTP response header carrying encoded global and per-user cache-invalidation epochs. */
const val DEFAULT_CACHE_EPOCH_HEADER: String = CACHE_EPOCH_HEADER_NAME

/**
 * Global and per-user cache-invalidation epoch pair encoded in `X-Cache-Epoch` headers.
 *
 * Wire format aligns 1:1 with `Abeta-dev/go-libs/cacheepoch`: `"g:<global>:u:<user>"`
 * (or global-only `"g:<global>"` where [userEpoch] defaults to `0L`).
 */
@Serializable
data class CacheEpochs(
    @SerialName("global_epoch")
    val globalEpoch: Long = 0L,
    @SerialName("user_epoch")
    val userEpoch: Long = 0L,
) {
    init {
        require(globalEpoch >= 0L) { "globalEpoch must be non-negative, got $globalEpoch" }
        require(userEpoch >= 0L) { "userEpoch must be non-negative, got $userEpoch" }
    }

    /** Encodes global and per-user epochs into canonical wire format `"g:<global>:u:<user>"`. */
    fun formatHeader(): String = "$GLOBAL_PREFIX$globalEpoch$USER_SEPARATOR$userEpoch"

    /** Encodes only the global epoch into the global-only wire format `"g:<global>"`. */
    fun formatGlobalHeader(): String = "$GLOBAL_PREFIX$globalEpoch"

    companion object {
        /** Baseline zero epochs (`g:0:u:0`). */
        val ZERO: CacheEpochs = CacheEpochs(globalEpoch = 0L, userEpoch = 0L)
    }
}

/**
 * Result of advancing tracked cache-invalidation high-water marks against an observed response.
 */
data class CacheEpochInvalidation(
    val invalidateGlobal: Boolean,
    val invalidateUser: Boolean,
    val current: CacheEpochs,
) {
    /** `true` when either global or per-user caches need invalidation. */
    val shouldInvalidate: Boolean
        get() = invalidateGlobal || invalidateUser
}

/**
 * Strict wire-format encoder and parser for the `X-Cache-Epoch` protocol.
 */
object CacheEpochHeader {
    /** Canonical HTTP response header name (`X-Cache-Epoch`). */
    const val DEFAULT_CACHE_EPOCH_HEADER: String = CACHE_EPOCH_HEADER_NAME

    /** Encodes [epochs] into canonical wire format `"g:<global>:u:<user>"`. */
    fun format(epochs: CacheEpochs): String = epochs.formatHeader()

    /** Encodes only [globalEpoch] into the global-only wire format `"g:<global>"`. */
    fun formatGlobal(globalEpoch: Long): String {
        require(globalEpoch >= 0L) { "globalEpoch must be non-negative, got $globalEpoch" }
        return "$GLOBAL_PREFIX$globalEpoch"
    }

    /**
     * Strictly parses either canonical `"g:<global>:u:<user>"` or global-only `"g:<global>"`
     * header values into non-negative [CacheEpochs] (setting `userEpoch = 0L` for global-only).
     *
     * Returns `null` on `null`/empty inputs, leading/trailing/internal whitespace, CR/LF or
     * control characters, sign prefixes (`+`/`-`), leading zeros on multi-digit integers (`01`),
     * non-ASCII digits, extra segments, or signed 64-bit [Long] overflow.
     */
    fun parse(raw: String?): CacheEpochs? {
        if (raw == null || raw.length > MAX_FORMATTED_HEADER_LEN || !raw.startsWith(GLOBAL_PREFIX)) {
            return null
        }
        val rest = raw.substring(GLOBAL_PREFIX.length)
        val userSepIndex = rest.indexOf(USER_SEPARATOR)
        return if (userSepIndex < 0) {
            parseCanonicalNonNegativeLong(rest)?.let { globalEpoch ->
                CacheEpochs(globalEpoch = globalEpoch, userEpoch = 0L)
            }
        } else {
            val globalRaw = rest.substring(0, userSepIndex)
            val userRaw = rest.substring(userSepIndex + USER_SEPARATOR.length)
            val globalEpoch = parseCanonicalNonNegativeLong(globalRaw)
            val userEpoch = parseCanonicalNonNegativeLong(userRaw)
            if (globalEpoch != null && userEpoch != null) {
                CacheEpochs(globalEpoch = globalEpoch, userEpoch = userEpoch)
            } else {
                null
            }
        }
    }

    /**
     * Performs a case-insensitive lookup for [headerName] (default [DEFAULT_CACHE_EPOCH_HEADER])
     * in [headers] and strictly parses its value via [parse].
     */
    fun parseFromHeaders(
        headers: Map<String, String>,
        headerName: String = DEFAULT_CACHE_EPOCH_HEADER,
    ): CacheEpochs? {
        val raw = headers.entries.firstOrNull { it.key.equals(headerName, ignoreCase = true) }?.value
        return parse(raw)
    }

    private fun parseCanonicalNonNegativeLong(segment: String): Long? {
        val isInvalid =
            segment.isEmpty() ||
                segment.length > MAX_LONG_DIGITS ||
                (segment.length > 1 && segment[0] == '0') ||
                segment.any { ch -> ch !in '0'..'9' }
        return if (isInvalid) null else segment.toLongOrNull()
    }
}

/**
 * Thread-safe, lock-free pure-KMP monotonic high-water tracker for `X-Cache-Epoch` headers.
 *
 * Out-of-order lagging responses carrying lower epochs never roll back tracked high-water marks
 * and never trigger spurious invalidations. Concurrent updates are linearized via compare-and-set
 * on [MutableStateFlow], guaranteeing zero lost updates and single-fire invalidation per bump.
 */
class CacheEpochTracker(
    initial: CacheEpochs = CacheEpochs.ZERO,
) {
    private val state = MutableStateFlow(initial)

    /** Snapshot of the highest global and per-user cache epochs observed so far. */
    val current: CacheEpochs
        get() = state.value

    /** Reactive stream of monotonic [CacheEpochs] high-water marks. */
    val epochs: StateFlow<CacheEpochs> = state.asStateFlow()

    /**
     * Records [observed] epochs against tracked high-water marks and returns which cache scopes
     * (global and/or per-user) advanced.
     */
    fun observe(observed: CacheEpochs): CacheEpochInvalidation {
        while (true) {
            val previous = state.value
            val decision = observe(previous = previous, observed = observed)
            if (!decision.shouldInvalidate || state.compareAndSet(previous, decision.current)) {
                return decision
            }
        }
    }

    /**
     * Parses [rawHeader] via [CacheEpochHeader.parse] and applies it monotonically. Missing or
     * malformed headers fail open without mutating state or triggering invalidations.
     */
    fun observeHeader(rawHeader: String?): CacheEpochInvalidation {
        val parsed = CacheEpochHeader.parse(rawHeader)
        return if (parsed == null) {
            CacheEpochInvalidation(
                invalidateGlobal = false,
                invalidateUser = false,
                current = state.value,
            )
        } else {
            observe(parsed)
        }
    }

    /**
     * Performs a case-insensitive lookup for [headerName] (default
     * [CacheEpochHeader.DEFAULT_CACHE_EPOCH_HEADER]) in [headers] and applies it via
     * [observeHeader].
     */
    fun observeHeaders(
        headers: Map<String, String>,
        headerName: String = CacheEpochHeader.DEFAULT_CACHE_EPOCH_HEADER,
    ): CacheEpochInvalidation {
        val raw = headers.entries.firstOrNull { it.key.equals(headerName, ignoreCase = true) }?.value
        return observeHeader(raw)
    }

    /** Resets both global and per-user tracked epochs (e.g. full cache clear or test reset). */
    fun reset(epochs: CacheEpochs = CacheEpochs.ZERO) {
        state.value = epochs
    }

    /**
     * Resets only the per-user epoch to `0L` while preserving the tracked global epoch
     * (e.g. on user sign-out or account switch).
     */
    fun resetUserEpoch() {
        while (true) {
            val previous = state.value
            if (previous.userEpoch == 0L) {
                return
            }
            if (state.compareAndSet(previous, previous.copy(userEpoch = 0L))) {
                return
            }
        }
    }

    companion object {
        /**
         * Pure, stateless monotonic transition helper computing invalidation flags and the next
         * high-water [CacheEpochs] from [previous] and [observed].
         */
        fun observe(
            previous: CacheEpochs,
            observed: CacheEpochs,
        ): CacheEpochInvalidation {
            val invalidateGlobal = observed.globalEpoch > previous.globalEpoch
            val invalidateUser = observed.userEpoch > previous.userEpoch
            val next =
                if (invalidateGlobal || invalidateUser) {
                    CacheEpochs(
                        globalEpoch = maxOf(previous.globalEpoch, observed.globalEpoch),
                        userEpoch = maxOf(previous.userEpoch, observed.userEpoch),
                    )
                } else {
                    previous
                }
            return CacheEpochInvalidation(
                invalidateGlobal = invalidateGlobal,
                invalidateUser = invalidateUser,
                current = next,
            )
        }
    }
}

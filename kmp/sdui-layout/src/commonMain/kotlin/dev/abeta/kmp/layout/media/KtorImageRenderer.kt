package dev.abeta.kmp.layout.media

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import dev.abeta.kmp.atoms.atoms.UiImageRenderer
import dev.abeta.kmp.atoms.atoms.resolveContentScale
import dev.abeta.kmp.atoms.tokens.resolve
import dev.abeta.kmp.contracts.ImageAtom
import dev.abeta.kmp.core.coroutines.DefaultDispatcherProvider
import dev.abeta.kmp.core.error.NetworkError
import dev.abeta.kmp.core.error.SerializationError
import dev.abeta.kmp.core.error.ValidationError
import dev.abeta.kmp.core.resilience.SingleFlight
import dev.abeta.kmp.core.result.AppResult
import dev.abeta.kmp.tokens.ThemeTokens
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray

private const val BYTES_PER_PIXEL = 4L

internal expect fun decodeImageBitmapOrNull(bytes: ByteArray): ImageBitmap?

private fun estimateBitmapBytes(bitmap: ImageBitmap): Long {
    val pixelBytes = bitmap.width.toLong() * bitmap.height.toLong() * BYTES_PER_PIXEL
    return maxOf(1L, pixelBytes)
}

/**
 * Port for fetching raw encoded image bytes from a remote URL or asset URI.
 */
fun interface ImageBytesFetcher {
    /** Downloads raw image bytes for [url]. */
    suspend fun fetch(url: String): AppResult<ByteArray>
}

/**
 * [ImageBytesFetcher] implementation backed by Ktor [HttpClient].
 */
class KtorImageBytesFetcher(
    private val httpClient: HttpClient,
) : ImageBytesFetcher {
    @Suppress("TooGenericExceptionCaught")
    override suspend fun fetch(url: String): AppResult<ByteArray> {
        if (url.isBlank()) {
            return AppResult.Failure(
                ValidationError(
                    field = "url",
                    message = "Image URL must not be blank.",
                ),
            )
        }
        return try {
            httpClient.prepareGet(url).execute { response ->
                val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                when {
                    !response.status.isSuccess() -> {
                        AppResult.Failure(
                            NetworkError(
                                statusCode = response.status.value,
                                message = "Image fetch failed for '$url': HTTP ${response.status.value}",
                            ),
                        )
                    }

                    contentLength != null && contentLength > MAX_IMAGE_BYTES -> {
                        payloadTooLargeFailure(url = url, field = "contentLength", actualBytes = contentLength)
                    }

                    else -> {
                        val packet =
                            response.bodyAsChannel().readBuffer(max = MAX_IMAGE_BYTES.toLong() + 1L)
                        val bytes = packet.readByteArray()
                        if (bytes.size > MAX_IMAGE_BYTES) {
                            payloadTooLargeFailure(url = url, field = "body", actualBytes = bytes.size.toLong())
                        } else {
                            AppResult.Success(bytes)
                        }
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            AppResult.Failure(
                NetworkError(
                    statusCode = null,
                    message = throwable.message ?: "Failed to fetch image '$url'",
                    cause = throwable,
                ),
            )
        }
    }

    private fun payloadTooLargeFailure(
        url: String,
        field: String,
        actualBytes: Long,
    ): AppResult<ByteArray> =
        AppResult.Failure(
            ValidationError(
                field = field,
                message =
                    "Image payload at '$url' exceeds maximum allowed size of " +
                        "$MAX_IMAGE_BYTES bytes ($actualBytes bytes).",
            ),
        )

    companion object {
        const val MAX_IMAGE_BYTES: Int = 10 * 1024 * 1024
    }
}

/**
 * [UiImageRenderer] backed by [ImageBytesFetcher] with single-flight coalescing, off-main bitmap
 * decoding, flicker-free synchronous cache peek, and a byte- & entry-bounded LRU [ImageBitmap] cache.
 */
class KtorImageRenderer(
    private val fetcher: ImageBytesFetcher,
    private val maxCacheEntries: Int = DEFAULT_MAX_CACHE_ENTRIES,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val decodeDispatcher: CoroutineDispatcher = DefaultDispatcherProvider().default,
) : UiImageRenderer {
    init {
        require(maxCacheEntries >= 1) { "maxCacheEntries must be >= 1." }
        require(maxCacheBytes >= 1L) { "maxCacheBytes must be >= 1." }
    }

    private val cacheMutex = Mutex()
    private val lruCache = linkedMapOf<String, CachedBitmapEntry>()
    private var totalCacheBytes: Long = 0L
    private val cacheSnapshot = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    private val pendingClear = MutableStateFlow(false)
    private val inFlight = SingleFlight<String, AppResult<ImageBitmap>>()

    /**
     * Synchronously peeks the in-memory cache snapshot for [url] so [render] can skip the
     * initial loading frame on warm cache hits.
     */
    fun peekCachedBitmap(url: String): ImageBitmap? {
        val cleanUrl = url.trim()
        return if (cleanUrl.isEmpty()) null else cacheSnapshot.value[cleanUrl]
    }

    /**
     * Loads and decodes the image at [url], returning a cached [ImageBitmap] on LRU hit.
     */
    suspend fun loadBitmap(url: String): AppResult<ImageBitmap> {
        val cleanUrl = url.trim()
        val cached = if (cleanUrl.isNotEmpty()) getFromCache(cleanUrl) else null
        return when {
            cleanUrl.isEmpty() -> {
                AppResult.Failure(
                    ValidationError(
                        field = "url",
                        message = "Image URL must not be blank.",
                    ),
                )
            }

            cached != null -> {
                AppResult.Success(cached)
            }

            else -> {
                inFlight.execute(cleanUrl) {
                    fetchAndDecodeBitmap(cleanUrl)
                }
            }
        }
    }

    private suspend fun fetchAndDecodeBitmap(cleanUrl: String): AppResult<ImageBitmap> {
        val cached = getFromCache(cleanUrl)
        return if (cached != null) {
            AppResult.Success(cached)
        } else {
            when (val bytesResult = fetcher.fetch(cleanUrl)) {
                is AppResult.Failure -> {
                    bytesResult
                }

                is AppResult.Success -> {
                    val bitmap =
                        withContext(decodeDispatcher) {
                            decodeImageBitmapOrNull(bytesResult.value)
                        }
                    if (bitmap != null) {
                        putInCache(cleanUrl, bitmap)
                        AppResult.Success(bitmap)
                    } else {
                        AppResult.Failure(
                            SerializationError(
                                message = "Unable to decode image bitmap from '$cleanUrl'.",
                            ),
                        )
                    }
                }
            }
        }
    }

    /** Clears all cached bitmaps from memory. */
    suspend fun clearCache() {
        cacheMutex.withLock {
            pendingClear.value = false
            lruCache.clear()
            totalCacheBytes = 0L
            cacheSnapshot.value = emptyMap()
        }
    }

    /**
     * Non-suspending cache clear suitable for DI teardown hooks (`onClose`).
     * Immediately drops the read snapshot and clears the backing LRU map synchronously when uncontended,
     * or defers backing-map reclamation to the next cache lock acquisition.
     */
    fun clearCacheSync() {
        cacheSnapshot.value = emptyMap()
        if (cacheMutex.tryLock()) {
            try {
                pendingClear.value = false
                lruCache.clear()
                totalCacheBytes = 0L
            } finally {
                cacheMutex.unlock()
            }
        } else {
            pendingClear.value = true
        }
    }

    internal suspend fun cacheSize(): Int =
        cacheMutex.withLock {
            if (pendingClear.value) {
                pendingClear.value = false
                lruCache.clear()
                totalCacheBytes = 0L
            }
            lruCache.size
        }

    internal suspend fun cacheBytes(): Long =
        cacheMutex.withLock {
            if (pendingClear.value) {
                pendingClear.value = false
                lruCache.clear()
                totalCacheBytes = 0L
            }
            totalCacheBytes
        }

    @Composable
    override fun render(
        atom: ImageAtom,
        modifier: Modifier,
    ) {
        val colors = ThemeTokens.colors
        val placeholder = atom.placeholderColor.resolve(fallback = colors.surface.secondary)
        val cachedBitmap = remember(atom.url) { peekCachedBitmap(atom.url) }
        var loadState by remember(atom.url) {
            mutableStateOf<ImageLoadState>(
                if (cachedBitmap != null) {
                    ImageLoadState.Loaded(cachedBitmap)
                } else {
                    ImageLoadState.Loading
                },
            )
        }

        LaunchedEffect(atom.url) {
            if (loadState is ImageLoadState.Loaded) {
                getFromCache(atom.url.trim())
                return@LaunchedEffect
            }
            loadState =
                when (val result = loadBitmap(atom.url)) {
                    is AppResult.Success -> ImageLoadState.Loaded(result.value)
                    is AppResult.Failure -> ImageLoadState.Failed
                }
        }

        when (val current = loadState) {
            is ImageLoadState.Loaded -> {
                Image(
                    bitmap = current.bitmap,
                    contentDescription = atom.contentDescription,
                    modifier = modifier,
                    contentScale = resolveContentScale(atom.scaleMode),
                )
            }

            ImageLoadState.Loading,
            ImageLoadState.Failed,
            -> {
                Box(modifier = modifier.background(placeholder))
            }
        }
    }

    private suspend fun getFromCache(key: String): ImageBitmap? =
        cacheMutex.withLock {
            if (pendingClear.value) {
                pendingClear.value = false
                lruCache.clear()
                totalCacheBytes = 0L
                cacheSnapshot.value = emptyMap()
                return@withLock null
            }
            val hit = lruCache.remove(key) ?: return@withLock null
            lruCache[key] = hit
            hit.bitmap
        }

    private suspend fun putInCache(
        key: String,
        bitmap: ImageBitmap,
    ) {
        cacheMutex.withLock {
            if (pendingClear.value) {
                pendingClear.value = false
                lruCache.clear()
                totalCacheBytes = 0L
            }
            val entryBytes = estimateBitmapBytes(bitmap)
            lruCache.remove(key)?.let { previous ->
                totalCacheBytes = (totalCacheBytes - previous.byteSize).coerceAtLeast(0L)
            }
            if (entryBytes > maxCacheBytes) {
                cacheSnapshot.value = lruCache.mapValues { it.value.bitmap }
                return@withLock
            }
            lruCache[key] = CachedBitmapEntry(bitmap = bitmap, byteSize = entryBytes)
            totalCacheBytes += entryBytes
            while (lruCache.size > maxCacheEntries || totalCacheBytes > maxCacheBytes) {
                val oldestKey = lruCache.keys.firstOrNull() ?: break
                val removed = lruCache.remove(oldestKey)
                if (removed != null) {
                    totalCacheBytes = (totalCacheBytes - removed.byteSize).coerceAtLeast(0L)
                }
            }
            cacheSnapshot.value = lruCache.mapValues { it.value.bitmap }
        }
    }

    private data class CachedBitmapEntry(
        val bitmap: ImageBitmap,
        val byteSize: Long,
    )

    private sealed interface ImageLoadState {
        data object Loading : ImageLoadState

        data class Loaded(
            val bitmap: ImageBitmap,
        ) : ImageLoadState

        data object Failed : ImageLoadState
    }

    companion object {
        const val DEFAULT_MAX_CACHE_ENTRIES: Int = 32
        const val DEFAULT_MAX_CACHE_BYTES: Long = 32L * 1024L * 1024L
    }
}

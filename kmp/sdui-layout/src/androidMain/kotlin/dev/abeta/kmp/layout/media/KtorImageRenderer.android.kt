package dev.abeta.kmp.layout.media

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

private const val MAX_DECODE_DIMENSION_PX = 2048

internal actual fun decodeImageBitmapOrNull(bytes: ByteArray): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return runCatching {
        val boundsOptions =
            BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)
        val sampleSize =
            computePowerOfTwoSampleSize(
                width = boundsOptions.outWidth,
                height = boundsOptions.outHeight,
                maxDimensionPx = MAX_DECODE_DIMENSION_PX,
            )
        val decodeOptions =
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)?.asImageBitmap()
    }.getOrNull()
}

internal fun computePowerOfTwoSampleSize(
    width: Int,
    height: Int,
    maxDimensionPx: Int,
): Int {
    if (width <= 0 || height <= 0 || maxDimensionPx <= 0) return 1
    var sampleSize = 1
    var currentWidth = width
    var currentHeight = height
    while (currentWidth > maxDimensionPx || currentHeight > maxDimensionPx) {
        sampleSize *= 2
        currentWidth /= 2
        currentHeight /= 2
    }
    return sampleSize
}

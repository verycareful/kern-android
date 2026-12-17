package dev.kern.shared.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pictures embedded in a document, decoded off the main thread at about the size they are shown.
 *
 * A decoded bitmap is kept in an LRU cache of an eighth of the heap, keyed by the picture's
 * bytes (by identity: each document holds one array per picture for as long as it is open)
 * and the sample size it was decoded at, so a picture that scrolls back into view or a slide
 * the user returns to draws without decoding again.
 */
object PictureCache {

    private class Key(val bytes: ByteArray, val sample: Int) {
        override fun equals(other: Any?): Boolean = other is Key && other.bytes === bytes && other.sample == sample
        override fun hashCode(): Int = 31 * System.identityHashCode(bytes) + sample
    }

    private val cache = object : LruCache<Key, Bitmap>((Runtime.getRuntime().maxMemory() / HEAP_SHARE).toInt()) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }

    /** The picture's size in pixels, read from its header alone; null when Android cannot decode it. */
    fun sizeOf(bytes: ByteArray): IntSize? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }
        return if (options.outWidth > 0 && options.outHeight > 0) IntSize(options.outWidth, options.outHeight) else null
    }

    /**
     * The largest power of two to divide [size] by that still leaves the picture at least
     * as large as [shown] on both sides, so it is never drawn upscaled, whether it is fitted
     * into its box or cropped to fill it.
     */
    fun sampleFor(size: IntSize, shown: IntSize): Int {
        if (shown.width <= 0 || shown.height <= 0) return 1
        var sample = 1
        while (size.width / (sample * 2) >= shown.width && size.height / (sample * 2) >= shown.height) sample *= 2
        return sample
    }

    /** The bitmap decoded at [sample], if the cache holds it. */
    fun cached(bytes: ByteArray, sample: Int): ImageBitmap? = cache.get(Key(bytes, sample))?.asImageBitmap()

    /** Any bitmap of these bytes the cache holds, the most detailed first. */
    fun anyCached(bytes: ByteArray): ImageBitmap? =
        cache.snapshot().entries
            .filter { it.key.bytes === bytes }
            .minByOrNull { it.key.sample }
            ?.value?.asImageBitmap()

    /** Decodes the picture at [sample], or returns the cached bitmap. Call it off the main thread. */
    fun decode(bytes: ByteArray, sample: Int): ImageBitmap? {
        val key = Key(bytes, sample)
        cache.get(key)?.let { return it.asImageBitmap() }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull() ?: return null
        cache.put(key, bitmap)
        return bitmap.asImageBitmap()
    }

    private const val HEAP_SHARE = 8L
}

/**
 * Draws the picture in [bytes], whose full size is [size], as [Image] would draw a bitmap of
 * that size: it lays out at the picture's own pixel size, so the layout is the same before
 * the bitmap is ready and whatever sample it was decoded at. Until the first decode finishes
 * the box is empty; [onFailed] is shown in its place if the decode fails.
 */
@Composable
fun DecodedPicture(
    bytes: ByteArray,
    size: IntSize,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    onFailed: @Composable () -> Unit = {},
) {
    var shown by remember(bytes) { mutableStateOf(IntSize.Zero) }
    var failed by remember(bytes) { mutableStateOf(false) }
    val sample = if (shown == IntSize.Zero) 0 else PictureCache.sampleFor(size, shown)
    val initial = remember(bytes) { PictureCache.anyCached(bytes) }
    val bitmap by produceState(initial, bytes, sample) {
        if (sample == 0) return@produceState
        PictureCache.cached(bytes, sample)?.let { value = it; return@produceState }
        val decoded = withContext(Dispatchers.Default) { PictureCache.decode(bytes, sample) }
        if (decoded == null) failed = true else value = decoded
    }
    if (failed) {
        onFailed()
        return
    }
    val painter = remember(bitmap, size) { PicturePainter(bitmap, size) }
    Image(
        painter = painter,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier.onSizeChanged { shown = it },
    )
}

/** Paints [image], whatever its own size, as a picture of [size] pixels; paints nothing while it is null. */
private class PicturePainter(private val image: ImageBitmap?, size: IntSize) : Painter() {
    override val intrinsicSize: Size = Size(size.width.toFloat(), size.height.toFloat())

    override fun DrawScope.onDraw() {
        val picture = image ?: return
        drawImage(
            image = picture,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(picture.width, picture.height),
            dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()),
        )
    }
}

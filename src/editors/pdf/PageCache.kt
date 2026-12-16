package dev.kern.editors.pdf

import android.graphics.Bitmap
import android.util.LruCache

/**
 * Pictures of PDF pages the engine has drawn, kept so a page that scrolls back into view shows
 * at once instead of being drawn again. The cache holds at most [maxBytes] of pixels and lets the
 * least recently used pages go first.
 *
 * A picture is keyed by the page, the width it was drawn at, the page's version and the document's
 * epoch, so an edit to a page or to the page count makes its older pictures unreachable.
 */
internal class PageCache(maxBytes: Int) {

    data class Key(val page: Int, val widthPx: Int, val version: Int, val epoch: Int)

    private val cache = object : LruCache<Key, Bitmap>(maxBytes.coerceAtLeast(1)) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }

    operator fun get(key: Key): Bitmap? = cache.get(key)

    /** Keeps [bitmap] under [key], unless it alone is larger than the whole cache. */
    fun put(key: Key, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }

    /** Lets every picture of [pages] go, the pages an edit changed. */
    fun drop(pages: Collection<Int>) {
        if (pages.isEmpty()) return
        for (key in cache.snapshot().keys) if (key.page in pages) cache.remove(key)
    }

    fun clear() = cache.evictAll()

    companion object {
        /** The share of the app's heap the cache may fill: an eighth. */
        private const val HEAP_SHARE = 8

        fun forHeap(): PageCache = PageCache((Runtime.getRuntime().maxMemory() / HEAP_SHARE).toInt())
    }
}

/**
 * The height over width of each page, for the space a page takes before its picture is drawn.
 * The first page's shape stands in for every page until all of them are read, and A4 portrait
 * stands in until the first page is.
 */
internal object PageShapes {

    /** A4 portrait: 297 mm over 210 mm. */
    const val A4_PORTRAIT = 1.414f

    fun of(index: Int, all: FloatArray?, first: Float?): Float =
        all?.getOrNull(index)?.takeIf { it > 0f } ?: first?.takeIf { it > 0f } ?: A4_PORTRAIT
}

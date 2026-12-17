package dev.kern.editors.pdf

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drawn PDF pages are kept by page, width, version and epoch, within a byte budget. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageCacheTest {

    private fun picture(width: Int = 10, height: Int = 10): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    private fun key(page: Int, width: Int = 10, version: Int = 0, epoch: Int = 0) = PageCache.Key(page, width, version, epoch)

    @Test
    fun aPageDrawnBefore_isFoundAtTheSameWidthVersionAndEpoch() {
        val cache = PageCache(1_000_000)
        val drawn = picture()
        cache.put(key(3), drawn)
        assertSame(drawn, cache[key(3)])
        assertNull(cache[key(3, width = 20)])
        assertNull(cache[key(3, version = 1)])
        assertNull(cache[key(3, epoch = 1)])
        assertNull(cache[key(4)])
    }

    @Test
    fun theLeastRecentlyUsedPage_goesFirstWhenTheBudgetIsFull() {
        val onePage = picture().allocationByteCount
        val cache = PageCache(onePage * 2)
        cache.put(key(0), picture())
        cache.put(key(1), picture())
        cache[key(0)]
        cache.put(key(2), picture())
        assertNull(cache[key(1)])
        assertEquals(10, cache[key(0)]?.width)
        assertEquals(10, cache[key(2)]?.width)
    }

    @Test
    fun aPictureLargerThanTheBudget_isNotKept() {
        val cache = PageCache(picture().allocationByteCount)
        cache.put(key(0), picture(width = 100, height = 100))
        assertNull(cache[key(0)])
    }

    @Test
    fun drop_letsGoOfEveryPictureOfTheChangedPages() {
        val cache = PageCache(1_000_000)
        cache.put(key(1), picture())
        cache.put(key(1, width = 20), picture())
        cache.put(key(2), picture())
        cache.drop(listOf(1))
        assertNull(cache[key(1)])
        assertNull(cache[key(1, width = 20)])
        assertEquals(10, cache[key(2)]?.width)
    }

    @Test
    fun aPagesShape_fallsBackToTheFirstPageThenToA4() {
        val all = floatArrayOf(1.5f, 0.5f)
        assertEquals(0.5f, PageShapes.of(1, all, first = 1.5f))
        assertEquals(1.5f, PageShapes.of(5, all, first = 1.5f))
        assertEquals(1.5f, PageShapes.of(1, null, first = 1.5f))
        assertEquals(PageShapes.A4_PORTRAIT, PageShapes.of(1, null, first = null))
        assertEquals(PageShapes.A4_PORTRAIT, PageShapes.of(0, floatArrayOf(0f), first = 0f))
    }
}

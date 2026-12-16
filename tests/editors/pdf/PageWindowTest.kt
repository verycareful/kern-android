package dev.kern.editors.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What is read per page is kept for a window of pages, and glyph boxes are packed into one array per line. */
class PageWindowTest {

    @Test
    fun readingPastTheWindow_letsThePageUsedLongestAgoGo() {
        val window = PageWindow<String>(pages = 3)
        window[0] = "a"
        window[1] = "b"
        window[2] = "c"
        window[0]
        window[3] = "d"
        assertNull(window[1])
        assertEquals(setOf(0, 2, 3), window.keys)
    }

    @Test
    fun readingThroughALongDocument_keepsOnlyTheWindow() {
        val window = PageWindow<Int>(pages = 20)
        for (page in 0 until 1_000) window[page] = page
        assertEquals((980 until 1_000).toSet(), window.keys)
    }

    @Test
    fun droppingChangedPages_leavesTheOthers() {
        val window = PageWindow<Int>(pages = 5)
        for (page in 0 until 4) window[page] = page
        window.keys.retainAll { it !in setOf(1, 2) }
        window.remove(3)
        assertEquals(setOf(0), window.keys)
    }

    @Test
    fun packedRects_readBackAsTheBoxesTheyHold() {
        val boxes = PackedRects(floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f))
        assertEquals(listOf(PageRect(0.1f, 0.2f, 0.3f, 0.4f), PageRect(0.5f, 0.6f, 0.7f, 0.8f)), boxes)
        assertEquals(2, boxes.size)
        assertEquals(PageRect(0.5f, 0.6f, 0.7f, 0.8f), boxes.last())
    }

    @Test(expected = IndexOutOfBoundsException::class)
    fun packedRects_refuseAnIndexPastTheEnd() {
        PackedRects(floatArrayOf(0f, 0f, 1f, 1f))[1]
    }

    @Test
    fun packedRects_feedTheGlyphsChosenForMarking() {
        val line = PdfTextLine("ab", PageRect(0f, 0f, 0.2f, 0.1f), PackedRects(floatArrayOf(0f, 0f, 0.1f, 0.1f, 0.1f, 0f, 0.2f, 0.1f)))
        val glyphs = PageGlyphs.of(listOf(line))
        assertEquals(2, glyphs.boxes.size)
        assertEquals(PageRect(0.1f, 0f, 0.2f, 0.1f), glyphs.boxes[1])
    }
}

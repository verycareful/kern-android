package dev.kern.shared.ui

import dev.kern.shared.ui.PinchAnchor.Laid
import dev.kern.shared.ui.PinchAnchor.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a page list and its rows scroll to once a pinch goes into the page widths. */
class PinchAnchorTest {

    @Test
    fun aRow_keepsThePointUnderThePinch() {
        // A 1000 px page in a 1000 px row, pinched to twice its width.
        assertEquals(500, PinchAnchor.rowScroll(0, 0, 1000, 1000, anchorX = 500f, factor = 2f))
        assertEquals(0, PinchAnchor.rowScroll(0, 0, 1000, 1000, anchorX = 0f, factor = 2f))
        assertEquals(1000, PinchAnchor.rowScroll(0, 0, 1000, 1000, anchorX = 1000f, factor = 2f))
    }

    @Test
    fun aRow_keepsEveryPointWhereThePinchDrewIt() {
        val viewport = 1080
        for ((page, scroll, anchor, factor) in listOf(
            Quad(1500f, 200, 300f, 1.4f),
            Quad(2400f, 1000, 900f, 0.8f),
            Quad(1200f, 60, 540f, 1.25f),
        )) {
            val oldMax = (page - viewport).toInt()
            val newMax = (page * factor - viewport).toInt()
            val newScroll = PinchAnchor.rowScroll(scroll, oldMax, newMax, viewport, anchor, factor)
            for (u in listOf(0f, page / 3, page / 2)) {
                val drawn = anchor + (u - scroll - anchor) * factor
                val laidOut = u * factor - newScroll
                assertEquals(drawn, laidOut, 1f)
            }
        }
    }

    @Test
    fun aRow_narrowerThanTheScreen_staysCentred() {
        assertEquals(0, PinchAnchor.rowScroll(0, 0, 0, 1000, anchorX = 200f, factor = 0.7f))
        assertEquals(0, PinchAnchor.rowScroll(500, 1000, 0, 1000, anchorX = 500f, factor = 0.5f))
    }

    @Test
    fun aRow_neverScrollsPastItsEnds() {
        assertEquals(0, PinchAnchor.rowScroll(0, 200, 800, 1000, anchorX = 0f, factor = 1.5f))
        assertEquals(800, PinchAnchor.rowScroll(200, 200, 800, 1000, anchorX = 1000f, factor = 1.5f))
    }

    @Test
    fun theList_keepsThePageUnderThePinch() {
        val laid = listOf(Laid(0, -100, 1000))
        assertEquals(Position(0, 600), PinchAnchor.listPosition(laid, anchorY = 400f, factor = 2f, gap = 10))
    }

    @Test
    fun theList_putsEarlierPagesAboveWhenThePagesShrink() {
        val laid = listOf(Laid(4, -200, 1000), Laid(5, 810, 1000))
        // Page 5 starts 855 px down; pages 4 and 3, at half height, fill the space above it.
        assertEquals(Position(3, 165), PinchAnchor.listPosition(laid, anchorY = 900f, factor = 0.5f, gap = 10))
    }

    @Test
    fun theList_stopsAtTheFirstPage() {
        val laid = listOf(Laid(0, 0, 1000), Laid(1, 1010, 1000))
        assertEquals(Position(0, 0), PinchAnchor.listPosition(laid, anchorY = 900f, factor = 0.5f, gap = 10))
    }

    @Test
    fun thePointUnderThePinch_isFoundOnItsItem_orTheOneAboveAGap() {
        val laid = listOf(Laid(2, 0, 400), Laid(3, 410, 200))
        assertEquals(laid[0] to 0.25f, PinchAnchor.under(laid, anchorY = 100f, gap = 10))
        assertEquals(laid[1] to 0.5f, PinchAnchor.under(laid, anchorY = 510f, gap = 10))
        assertEquals(laid[0] to 1f, PinchAnchor.under(laid, anchorY = 405f, gap = 10))
        assertEquals(laid[1] to 1f, PinchAnchor.under(laid, anchorY = 900f, gap = 10))
    }

    @Test
    fun anEmptyList_hasNoPosition() {
        assertNull(PinchAnchor.listPosition(emptyList(), 100f, 2f, 10))
        assertNull(PinchAnchor.under(emptyList(), 100f, 10))
    }

    private data class Quad(val page: Float, val scroll: Int, val anchor: Float, val factor: Float)
}

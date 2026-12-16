package dev.kern.shared.ui

import dev.kern.shared.CellMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the spreadsheet grid's columns, rows and merged regions fall while it scrolls. */
class GridGeometryTest {

    private val axis = GridAxis(count = 5, defaultPx = 10, customPx = mapOf(1 to 30, 3 to 0))

    @Test
    fun offsets_addEveryEarlierSize() {
        assertEquals(listOf(0, 10, 40, 50, 50, 60), (0..5).map(axis::offset))
        assertEquals(60, axis.end)
        assertEquals(30, axis.size(1))
        assertEquals(0, axis.size(3))
    }

    @Test
    fun offsetsPastTheEnd_continueAtTheDefaultSize() {
        assertEquals(80, axis.offset(7))
        assertEquals(10, axis.size(6))
        assertEquals(-20, axis.offset(-2))
    }

    @Test
    fun indexAt_findsTheIndexAPositionFallsIn() {
        assertEquals(0, axis.indexAt(0))
        assertEquals(0, axis.indexAt(9))
        assertEquals(1, axis.indexAt(10))
        assertEquals(1, axis.indexAt(39))
        assertEquals(2, axis.indexAt(40))
        // A zero sized index starts where the next one does; the position falls in the later one.
        assertEquals(4, axis.indexAt(50))
        assertEquals(4, axis.indexAt(500))
    }

    @Test
    fun indexAt_matchesALinearScanOverManyCustomSizes() {
        val custom = (0 until 10_000).associateWith { 10 + it % 7 }
        val big = GridAxis(12_000, 12, custom)
        var expected = 0
        for (position in 0 until big.end step 37) {
            while (expected + 1 < big.count && big.offset(expected + 1) <= position) expected++
            assertEquals(expected, big.indexAt(position))
        }
    }

    @Test
    fun visible_coversTheViewportPlusOne() {
        assertEquals(1..3, axis.visible(scroll = 15, length = 30))
        assertEquals(4..4, axis.visible(scroll = 55, length = 30))
        assertTrue(GridAxis(0, 10, emptyMap()).visible(0, 100).isEmpty())
    }

    @Test
    fun merges_findTheRegionThatHoldsEachCell() {
        val regions = listOf(CellMerge(0, 1, 0, 1), CellMerge(5, 9, 2, 2), CellMerge(40, 41, 0, 3))
        val merges = GridMerges(regions, rows = 0..10, cols = 0..5)
        assertEquals(listOf(0, 1), merges.overlapping)
        assertEquals(0, merges.indexAt(1, 1))
        assertEquals(1, merges.indexAt(7, 2))
        assertEquals(-1, merges.indexAt(7, 3))
        assertEquals(-1, merges.indexAt(2, 0))
    }

    @Test
    fun merges_overlappingRegions_giveACellToTheFirstOne() {
        val regions = listOf(CellMerge(0, 3, 0, 3), CellMerge(2, 5, 2, 5))
        val merges = GridMerges(regions, rows = 0..10, cols = 0..10)
        assertEquals(0, merges.indexAt(2, 2))
        assertEquals(1, merges.indexAt(4, 4))
    }

    @Test
    fun merges_aRegionLargerThanTheWindow_isOnlyMappedInsideIt() {
        val regions = listOf(CellMerge(0, 1_000_000, 0, 16_000))
        val merges = GridMerges(regions, rows = 500..520, cols = 10..15)
        assertEquals(listOf(0), merges.overlapping)
        assertEquals(0, merges.indexAt(510, 12))
        assertEquals(-1, merges.indexAt(600, 12))
    }
}

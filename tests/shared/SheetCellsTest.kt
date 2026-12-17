package dev.kern.shared

import org.junit.Assert.assertEquals
import org.junit.Test
import dev.kern.shared.find.FindOptions
import dev.kern.shared.find.FindQuery
import dev.kern.shared.find.GridSearch

/** The cells as read stay as they are; edits and inserted rows and columns sit on top by display position. */
class SheetCellsTest {

    private fun sample(): SheetCells = SheetCells.Builder().apply {
        row(0, arrayOf("a", "b"))
        row(2, arrayOf("", "", "c"))
    }.build()

    @Test
    fun builder_sizesToTheLastRowAndColumn_andPadsShortRows() {
        val cells = sample()
        assertEquals(3, cells.size)
        assertEquals(3, cells.columnCount)
        assertEquals(listOf(listOf("a", "b", ""), listOf("", "", ""), listOf("", "", "c")), cells)
    }

    @Test
    fun builder_reach_growsTheSheetPastItsValues() {
        val cells = SheetCells.Builder().apply { row(0, arrayOf("a")); reach(4, 2) }.build()
        assertEquals(5 to 3, cells.size to cells.columnCount)
    }

    @Test
    fun blank_isOneEmptyCell() {
        assertEquals(listOf(listOf("")), SheetCells.blank())
    }

    @Test
    fun edits_sitOnTopOfTheCellsAsRead() {
        val sheet = EditableSheet(sample())
        sheet[1, 1] = "x"
        assertEquals("x", sheet[1, 1])
        assertEquals("a", sheet[0, 0])
        assertEquals(listOf("", "x", ""), sheet[1])
    }

    @Test
    fun insertRow_movesLaterRowsAndTheirEditsDown() {
        val sheet = EditableSheet(sample())
        sheet[2, 0] = "edited"
        sheet.insertRow(1)
        assertEquals(4, sheet.size)
        assertEquals(listOf("a", "b", ""), sheet[0])
        assertEquals(listOf("", "", ""), sheet[1])
        assertEquals(listOf("edited", "", "c"), sheet[3])
        sheet.insertRow(0)
        assertEquals(listOf("edited", "", "c"), sheet[4])
        assertEquals(listOf("a", "b", ""), sheet[1])
    }

    @Test
    fun insertColumn_movesLaterColumnsAndTheirEditsRight() {
        val sheet = EditableSheet(sample())
        sheet[0, 1] = "B"
        sheet.insertColumn(1)
        assertEquals(4, sheet.columnCount)
        assertEquals(listOf("a", "", "B", ""), sheet[0])
        assertEquals(listOf("", "", "", "c"), sheet[2])
        sheet[0, 1] = "new"
        assertEquals(listOf("a", "new", "B", ""), sheet[0])
    }

    /** A sheet formatted to the last row and column a file can have, with little in it. */
    @Test(timeout = FIND_TIMEOUT_MS)
    fun find_passesOverBlankCells_andStillReachesEditsAndInsertedRows() {
        val sheet = EditableSheet(
            SheetCells.Builder().apply {
                row(0, arrayOf("cat"))
                row(500_000, arrayOf("", "cat"))
                reach(1_048_575, 16_383)
            }.build(),
        )
        sheet[10, 16_000] = "cat"
        sheet.insertRow(5)
        sheet.insertColumn(1)
        sheet[5, 3] = "cat"
        val finder = (FindQuery.compile("cat", FindOptions(matchCase = false, regex = false)) as FindQuery.Ready).finder
        assertEquals(
            listOf(0 to 0, 5 to 3, 11 to 16_001, 500_001 to 2),
            GridSearch.matches(finder, listOf(sheet)).map { it.key.row to it.key.col },
        )
    }

    @Test
    fun frozen_keepsTheSheetAsItWas() {
        val sheet = EditableSheet(sample())
        sheet[0, 0] = "before"
        val frozen = sheet.frozen()
        sheet[0, 0] = "after"
        sheet.insertRow(0)
        assertEquals(listOf(listOf("before", "b", ""), listOf("", "", ""), listOf("", "", "c")), frozen)
    }

    private companion object {
        /** Far more than the search needs, and far less than reading every blank cell would take. */
        const val FIND_TIMEOUT_MS = 20_000L
    }
}

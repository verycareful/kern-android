// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.word

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How the columns of a table share the width of the box they are drawn in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WordTableWidthsTest {

    private val grid = "<w:tbl><w:tblPr/><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"6000\"/></w:tblGrid>" +
        "<w:tr>${cell(para("a"))}${cell(para("b"))}</w:tr></w:tbl>"

    @Test
    fun columns_share_the_box_in_proportion() {
        assertEquals(listOf(200, 600), shareWidths(listOf(2000, 6000), box = 800, least = 110))
        assertEquals(listOf(200, 200), shareWidths(listOf(4320, 4320), box = 400, least = 110))
    }

    @Test
    fun a_narrow_column_keeps_the_least_width_and_the_others_share_the_rest() {
        assertEquals(listOf(110, 290), shareWidths(listOf(1000, 9000), box = 400, least = 110))
    }

    @Test
    fun columns_too_many_for_the_box_each_keep_the_least_width() {
        assertEquals(List(5) { 110 }, shareWidths(List(5) { 1000 }, box = 400, least = 110))
    }

    @Test
    fun columns_without_widths_are_shared_equally_and_fill_the_box_exactly() {
        assertEquals(listOf(133, 133, 134), shareWidths(listOf(0, 0, 0), box = 400, least = 110))
    }

    @Test
    fun a_column_without_a_width_makes_every_column_equal() {
        assertEquals(listOf(400, 400), shareWidths(listOf(3000, 0), box = 800, least = 110))
    }

    @Test
    fun a_table_reads_the_widths_of_its_grid() {
        val table = table(docx(grid))
        assertEquals(listOf(2000, 6000), table.gridWidths)
        assertEquals(listOf(2000, 6000), table.columnWeights(WordDocument.TableEdit.of(table.rows)))
    }

    @Test
    fun an_added_column_is_as_wide_as_its_neighbour() {
        val table = table(docx(grid))
        val edit = WordDocument.TableEdit.of(table.rows)
        assertEquals(listOf(2000, 2000, 6000), table.columnWeights(edit.insertColumn(1)))
        assertEquals(listOf(6000), table.columnWeights(edit.deleteColumn(0)))
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.kern.epubbridge.Block
import dev.kern.epubbridge.BlockKind
import dev.kern.epubbridge.CellPlace
import dev.kern.epubbridge.ListPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubBlocksTest {

    private fun cell(table: Int) = Block(BlockKind.TABLE_CELL, "c", cell = CellPlace(table, 0, 0, false))

    private fun item(level: Int, ordered: Boolean = true) =
        Block(BlockKind.LIST_ITEM, "i", list = ListPlace(level, ordered))

    @Test
    fun the_blocks_of_one_table_make_one_row() {
        val p = Block(BlockKind.PARAGRAPH, "p")
        val rows = unitsOf(listOf(p, cell(0), cell(0), cell(1), p))
        assertEquals(listOf(0..0, 1..2, 3..3, 4..4), rows.map { it.positions })
    }

    @Test
    fun numbered_items_count_within_their_list() {
        val blocks = listOf(
            item(0),
            item(1),
            item(1),
            item(0),
            Block(BlockKind.HEADING, "next", level = 2),
            item(0),
            item(0, ordered = false),
        )
        assertEquals(mapOf(0 to 1, 1 to 1, 2 to 2, 3 to 2, 5 to 1), listNumbers(blocks))
    }

    @Test
    fun a_typed_new_line_is_where_enter_was() {
        fun typed(text: String, at: Int) = TextFieldValue(text, TextRange(at))
        assertEquals(1, typedBreak("ab", typed("a\nb", 2)))
        assertEquals(2, typedBreak("ab", typed("ab\n", 3)))
        // A line break the block already had is not one typed.
        assertNull(typedBreak("a\nb", typed("a\nbc", 4)))
        assertNull(typedBreak("ab", typed("abc", 3)))
        // Two lines pasted at once stay one block.
        assertNull(typedBreak("", typed("x\ny\n", 4)))
    }
}

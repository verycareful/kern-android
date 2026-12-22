// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The editor's undo history: which typing joins one step, and positions for the unsaved mark. */
class EditHistoryTest {

    private var clock = 0L
    private val history = EditHistory(now = { clock })
    private var text = StringBuilder()

    /** Types or deletes as a keyboard does: [removed] chars at [start] give way to [inserted]. */
    private fun type(start: Int, removed: Int, inserted: String, typed: Boolean = true) {
        val gone = text.substring(start, start + removed)
        text.replace(start, start + removed, inserted)
        history.record(
            EditHistory.Edit(start, gone, inserted, TextRange(start + removed), TextRange(start + inserted.length), typed),
        )
        clock += 100
    }

    private fun undo() {
        val e = history.undo() ?: return
        text.replace(e.start, e.start + e.inserted.length, e.removed)
    }

    private fun redo() {
        val e = history.redo() ?: return
        text.replace(e.start, e.start + e.removed.length, e.inserted)
    }

    private fun typeAll(at: Int, chars: String) = chars.forEachIndexed { i, c -> type(at + i, 0, c.toString()) }

    @Test
    fun aWordTyped_isOneStep_andTheNextWordAnother() {
        typeAll(0, "hello world")
        undo()
        assertEquals("hello ", text.toString())
        undo()
        assertEquals("", text.toString())
        assertFalse(history.canUndo)
        redo()
        redo()
        assertEquals("hello world", text.toString())
    }

    @Test
    fun aNewLine_aPause_orAnEditElsewhere_startANewStep() {
        typeAll(0, "ab")
        type(2, 0, "\n")
        typeAll(3, "cd")
        clock += 5_000
        typeAll(5, "ef")
        type(0, 0, "x")
        undo()
        assertEquals("ab\ncdef", text.toString())
        undo()
        assertEquals("ab\ncd", text.toString())
        undo()
        assertEquals("ab\n", text.toString())
        undo()
        assertEquals("ab", text.toString())
    }

    @Test
    fun aKeyboardCorrectingAWord_staysInTheStep() {
        typeAll(0, "teh")
        type(0, 3, "the ")
        undo()
        assertEquals("", text.toString())
    }

    @Test
    fun backspacesAndForwardDeletes_joinOneStep() {
        text.append("one two")
        for (at in 6 downTo 4) type(at, 1, "")
        assertEquals("one ", text.toString())
        type(0, 1, "")
        type(0, 1, "")
        undo()
        assertEquals("one ", text.toString())
        undo()
        assertEquals("one two", text.toString())
    }

    @Test
    fun anEditThatIsNotTyping_isAlwaysItsOwnStep() {
        typeAll(0, "ab")
        type(2, 0, "cd", typed = false)
        type(4, 0, "e")
        undo()
        undo()
        assertEquals("ab", text.toString())
    }

    @Test
    fun positions_tellTheSavedTextApart() {
        val saved = history.position
        typeAll(0, "ab")
        val typed = history.position
        assertNotEquals(saved, typed)
        typeAll(2, "c")
        // Joined to the step, the text still changed, so its position is new.
        assertNotEquals(typed, history.position)
        undo()
        assertEquals(saved, history.position)
    }

    @Test
    fun undoneAsFarAsItGoes_aHistoryThatDroppedItsOldestStep_isNotAtItsStart() {
        val small = EditHistory(limit = 2, now = { clock })
        val loaded = small.position
        repeat(3) { small.record(EditHistory.Edit(it, "", "x", TextRange(it), TextRange(it + 1))) }
        while (small.canUndo) small.undo()
        // The first step can no longer be taken back, so its text is still there.
        assertNotEquals(loaded, small.position)
    }

    @Test
    fun theSameTextWrittenAgain_isNoStep_andKeepsWhatWasUndone() {
        typeAll(0, "ab")
        undo()
        val position = history.position
        history.record(EditHistory.Edit(0, "ab", "ab", TextRange(2), TextRange(2), typed = true))
        assertEquals(position, history.position)
        assertTrue(history.canRedo)
        assertFalse(history.canUndo)
    }

    @Test
    fun aNewStep_dropsWhatWasUndone_andTheOldestGoPastTheLimit() {
        val small = EditHistory(limit = 2, now = { clock })
        repeat(3) { small.record(EditHistory.Edit(it, "", "x", TextRange(it), TextRange(it + 1))) }
        assertTrue(small.undo() != null)
        assertTrue(small.undo() != null)
        assertNull(small.undo())
        small.redo()
        small.record(EditHistory.Edit(0, "", "y", TextRange.Zero, TextRange(1)))
        assertFalse(small.canRedo)
    }
}

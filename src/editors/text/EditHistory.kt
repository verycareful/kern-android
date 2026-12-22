// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange

/**
 * The undo history of the text editor. Each step keeps only the text it changed, so a
 * step costs as much as the edit, however long the file. Typing joins one step as
 * long as it stays in one word: a new line, a word begun after a space, a pause
 * longer than [pauseMs], or an edit elsewhere starts the next step, as in Android's
 * own text box. An edit that is not typing (a toolbar change, a replacement) is
 * always a step of its own.
 *
 * Every state of the text it can reach has a [position]; the file is unchanged when
 * the position is the one it was saved at, so undoing back to it clears the mark.
 */
class EditHistory(
    private val limit: Int = DEFAULT_LIMIT,
    private val pauseMs: Long = DEFAULT_PAUSE_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** One step: at [start], [removed] gave way to [inserted]. */
    data class Edit(
        val start: Int,
        val removed: String,
        val inserted: String,
        val selectionBefore: TextRange,
        val selectionAfter: TextRange,
        internal val typed: Boolean = false,
        internal val at: Long = 0,
        internal val id: Int = 0,
    )

    private val undone = ArrayDeque<Edit>()
    private val done = ArrayDeque<Edit>()
    private var lastId = 0

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** The step before the oldest one kept, whose state undoing leads back to: 0 while none was dropped. */
    private var startId = 0

    /** Names the state of the text: the step that made it, or [startId] once every step kept is undone. */
    var position by mutableIntStateOf(0)
        private set

    /**
     * Adds [edit] as a step, or to the last step when it continues the same typing. An edit that
     * writes the text already there, as a keyboard does when it takes up a word, is no step.
     */
    fun record(edit: Edit) {
        if (edit.removed == edit.inserted) return
        undone.clear()
        val time = now()
        val last = done.lastOrNull()
        val joined = if (last != null && edit.typed && last.typed && time - last.at <= pauseMs) join(last, edit) else null
        if (joined != null) {
            done.removeLast()
            done.addLast(joined.copy(at = time, id = ++lastId))
        } else {
            done.addLast(edit.copy(at = time, id = ++lastId))
            while (done.size > limit) startId = done.removeFirst().id
        }
        changed()
    }

    /** Takes back the last step and returns it, to be undone on the text; null when there is none. */
    fun undo(): Edit? {
        val edit = done.removeLastOrNull() ?: return null
        undone.addLast(edit)
        changed()
        return edit
    }

    /** Puts back the last step taken back and returns it, to be redone on the text; null when there is none. */
    fun redo(): Edit? {
        val edit = undone.removeLastOrNull() ?: return null
        done.addLast(edit)
        changed()
        return edit
    }

    /** Forgets every step, as for a newly opened file. */
    fun clear() {
        done.clear()
        undone.clear()
        startId = 0
        changed()
    }

    private fun changed() {
        canUndo = done.isNotEmpty()
        canRedo = undone.isNotEmpty()
        position = done.lastOrNull()?.id ?: startId
    }

    /** [last] and [next] as one step, or null when [next] starts a step of its own. */
    private fun join(last: Edit, next: Edit): Edit? {
        val end = last.start + last.inserted.length
        // Inside what the last step typed, or right after it: one word typed and corrected.
        if (next.start >= last.start && next.start + next.removed.length <= end && last.inserted.isNotEmpty()) {
            if ('\n' in next.inserted) return null
            if (next.start == end && last.inserted.last().isWhitespace() && next.inserted.firstOrNull()?.isWhitespace() == false) return null
            val from = next.start - last.start
            val inserted = last.inserted.substring(0, from) + next.inserted + last.inserted.substring(from + next.removed.length)
            return last.copy(inserted = inserted, selectionAfter = next.selectionAfter)
        }
        // Deleting on from the last deletion, backwards or forwards.
        if (last.inserted.isEmpty() && next.inserted.isEmpty()) {
            if ('\n' in next.removed) return null
            return when {
                next.start + next.removed.length == last.start ->
                    last.copy(start = next.start, removed = next.removed + last.removed, selectionAfter = next.selectionAfter)
                next.start == last.start ->
                    last.copy(removed = last.removed + next.removed, selectionAfter = next.selectionAfter)
                else -> null
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_LIMIT = 500
        const val DEFAULT_PAUSE_MS = 2_000L
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.Align
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.Movement
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.Target
import java.text.BreakIterator

/** Shift+Enter: a line break inside a paragraph, as the engine takes it. */
internal const val LINE_BREAK = '\u000B'

/**
 * The text of one body as the keyboard sees it: its paragraphs joined by `\n`, with offsets in UTF-16 units.
 * The selection runs between [anchor] and [focus]; [composing] is what an input method has not yet committed.
 */
data class TextState(
    val paragraphs: List<String>,
    val anchor: Int,
    val focus: Int,
    val composing: IntRange? = null,
    /** The caret keeps to the text before the place, where the two sides stand apart. */
    val upstream: Boolean = false,
) {
    val text: String by lazy { paragraphs.joinToString("\n") }
    val start: Int get() = minOf(anchor, focus)
    val end: Int get() = maxOf(anchor, focus)
    val collapsed: Boolean get() = anchor == focus
    val selected: String get() = text.substring(start, end)

    fun position(offset: Int): Position {
        var left = offset.coerceIn(0, text.length)
        var paragraph = 0
        while (paragraph < paragraphs.lastIndex && left > paragraphs[paragraph].length) {
            left -= paragraphs[paragraph].length + 1
            paragraph++
        }
        return Position(paragraph, left)
    }

    fun offset(at: Position): Int {
        val paragraph = at.paragraph.coerceIn(0, paragraphs.lastIndex)
        var offset = 0
        for (i in 0 until paragraph) offset += paragraphs[i].length + 1
        return offset + at.offset.coerceIn(0, paragraphs[paragraph].length)
    }
}

/**
 * Typing and selecting in one text body of an open deck. Every change goes to the engine at once, so the keyboard reads
 * back exactly what the slide holds. [onChanges] is told what each change did, so the slide can be drawn again.
 */
class SlideTextEditor(
    private val deck: SlidesDeck,
    val target: Target,
    at: Position,
    upstream: Boolean,
    private val onChanges: (Changes) -> Unit,
) {
    var state by mutableStateOf(load(TextState(listOf(""), 0, 0), at, upstream))
        private set

    /** A format asked for at a caret, given to the text typed next. */
    var pending by mutableStateOf<RunChange?>(null)
        private set

    /** The column kept while moving up and down. */
    private var column: Double? = null

    private fun load(before: TextState, at: Position, upstream: Boolean): TextState {
        val fresh = before.copy(paragraphs = deck.paragraphs(target).ifEmpty { listOf("") }, composing = null)
        val offset = fresh.offset(at)
        return fresh.copy(anchor = offset, focus = offset, upstream = upstream)
    }

    /** Reads the paragraphs again, keeping the selection and composing range where they still fit. */
    private fun refresh(anchor: Int = state.anchor, focus: Int = state.focus, composing: IntRange? = state.composing) {
        val paragraphs = deck.paragraphs(target).ifEmpty { listOf("") }
        val length = paragraphs.sumOf { it.length } + paragraphs.size - 1
        state = TextState(
            paragraphs,
            anchor.coerceIn(0, length),
            focus.coerceIn(0, length),
            composing?.let { it.first.coerceIn(0, length) until (it.last + 1).coerceIn(0, length) }?.takeUnless { it.isEmpty() },
        )
    }

    /** Runs a change that may fail part way, so the text read back still matches the deck. */
    private inline fun <T> guarded(change: () -> T): T = try {
        change()
    } catch (e: SlidesException) {
        refresh(composing = null)
        throw e
    }

    private fun replaced(): Pair<Int, Int> =
        state.composing?.let { it.first to it.last + 1 } ?: (state.start to state.end)

    /** Where an input method asks the cursor to go after [start]..[end] was written. */
    private fun cursorAfter(start: Int, end: Int, newCursorPosition: Int): Int =
        if (newCursorPosition > 0) end + newCursorPosition - 1 else start + newCursorPosition

    /** Writes [text] over the composing range, or the selection, and keeps it. */
    fun commitText(text: String, newCursorPosition: Int) = guarded {
        val typed = normalized(text)
        column = null
        val (start, end) = replaced()
        val before = state
        val changes = if (before.composing != null) {
            val composed = deck.compose(target, before.position(start), before.position(end), typed)
            deck.commit()
            composed.changes
        } else if (typed.isNotEmpty() || start != end) {
            deck.insertText(target, before.position(start), before.position(end), typed)
        } else {
            null
        }
        val inserted = start + typed.length
        val cursor = cursorAfter(start, inserted, newCursorPosition)
        refresh(cursor, cursor, null)
        changes?.let(onChanges)
        applyPending(start, inserted)
    }

    /** Writes [text] over the composing range, or the selection, still to be changed by the input method. */
    fun setComposingText(text: String, newCursorPosition: Int) = guarded {
        val typed = normalized(text)
        column = null
        val (start, end) = replaced()
        val before = state
        val composed = deck.compose(target, before.position(start), before.position(end), typed)
        refresh(start, start, null)
        val from = state.offset(composed.from)
        val to = state.offset(composed.to)
        val cursor = cursorAfter(from, to, newCursorPosition)
        refresh(cursor, cursor, (from until to).takeUnless { it.isEmpty() })
        if (to <= from) deck.commit()
        onChanges(composed.changes)
    }

    fun setComposingRegion(start: Int, end: Int) {
        val length = state.text.length
        val from = minOf(start, end).coerceIn(0, length)
        val to = maxOf(start, end).coerceIn(0, length)
        deck.commit()
        state = state.copy(composing = (from until to).takeUnless { it.isEmpty() })
    }

    fun finishComposing() {
        val composing = state.composing ?: return
        deck.commit()
        state = state.copy(composing = null)
        applyPending(composing.first, composing.last + 1)
    }

    fun setSelection(anchor: Int, focus: Int, upstream: Boolean = false) {
        val length = state.text.length
        val a = anchor.coerceIn(0, length)
        val f = focus.coerceIn(0, length)
        if (a != state.anchor || f != state.focus) {
            column = null
            pending = null
        }
        state = state.copy(anchor = a, focus = f, upstream = upstream)
    }

    fun selectAll() = setSelection(0, state.text.length)

    /** Selects the word at [offset], or puts the caret there when no word holds it. */
    fun selectWord(offset: Int) {
        val word = wordAround(offset)
        if (word == null) setSelection(offset, offset) else setSelection(word.first, word.last + 1)
    }

    private fun wordAround(offset: Int): IntRange? {
        val text = state.text
        val words = BreakIterator.getWordInstance().apply { setText(text) }
        var start = words.first()
        var end = words.next()
        while (end != BreakIterator.DONE) {
            if (offset in start..end && text.substring(start, end).any(Char::isLetterOrDigit)) return start until end
            start = end
            end = words.next()
        }
        return null
    }

    /** Deletes [before] units ahead of the selection and [after] behind it, never splitting a pair of them. */
    fun deleteSurrounding(before: Int, after: Int) = guarded {
        deck.commit()
        val text = state.text
        var from = (state.start - before.coerceAtLeast(0)).coerceAtLeast(0)
        if (from in 1 until text.length && text[from].isLowSurrogate()) from--
        var to = (state.end + after.coerceAtLeast(0)).coerceAtMost(text.length)
        if (to in 1 until text.length && text[to].isLowSurrogate()) to++
        val composing = state.composing
        val (start, end) = state.start to state.end
        val removedAfter = to - end
        val removedBefore = start - from
        if (removedAfter > 0) delete(end, to, anchor = state.anchor, focus = state.focus)
        if (removedBefore > 0) delete(from, start, anchor = state.anchor - removedBefore, focus = state.focus - removedBefore)
        if (composing != null) {
            refresh(composing = adjusted(composing, from, start, end, to))
        }
    }

    /** [composing] after the units in from..start and end..to are gone. */
    private fun adjusted(composing: IntRange, from: Int, start: Int, end: Int, to: Int): IntRange? {
        fun moved(offset: Int): Int = when {
            offset <= from -> offset
            offset <= start -> from
            offset <= end -> offset - (start - from)
            offset <= to -> end - (start - from)
            else -> offset - (start - from) - (to - end)
        }
        return (moved(composing.first) until moved(composing.last + 1)).takeUnless { it.isEmpty() }
    }

    /** As [deleteSurrounding], counting code points. */
    fun deleteSurroundingCodePoints(before: Int, after: Int) {
        val text = state.text
        var from = state.start
        repeat(before.coerceAtLeast(0)) { if (from > 0) from -= Character.charCount(text.codePointBefore(from)) }
        var to = state.end
        repeat(after.coerceAtLeast(0)) { if (to < text.length) to += Character.charCount(text.codePointAt(to)) }
        deleteSurrounding(state.start - from, to - state.end)
    }

    private fun delete(from: Int, to: Int, anchor: Int = from, focus: Int = from) {
        if (to <= from) return
        val changes = deck.deleteText(target, state.position(from), state.position(to))
        refresh(anchor, focus, null)
        onChanges(changes)
    }

    fun deleteSelection() = guarded {
        finishComposing()
        delete(state.start, state.end)
    }

    /** The Backspace key, or the Delete key when [forward]; a [word] at a time with Ctrl. */
    fun backspace(word: Boolean, forward: Boolean = false) = guarded {
        finishComposing()
        column = null
        if (!state.collapsed) {
            delete(state.start, state.end)
            return@guarded
        }
        val at = state.focus
        val position = state.position(at)
        val paragraph = state.paragraphs[position.paragraph]
        val edge = if (forward) position.offset == paragraph.length else position.offset == 0
        val other = if (edge) {
            (if (forward) at + 1 else at - 1).coerceIn(0, state.text.length)
        } else {
            val movement = when {
                forward -> if (word) Movement.WordForward else Movement.ClusterForward
                else -> if (word) Movement.WordBack else Movement.ClusterBack
            }
            state.offset(deck.move(target, position, state.upstream, movement).first)
        }
        delete(minOf(at, other), maxOf(at, other))
    }

    /**
     * Moves the caret, or with [extend] the end of the selection. [movement] up or down is given the column by this
     * editor, whatever it holds. Without [extend], a move back or forward out of a selection goes to that end of it.
     */
    fun move(movement: Movement, extend: Boolean) = guarded {
        finishComposing()
        val vertical = movement is Movement.LineUp || movement is Movement.LineDown
        if (!extend && !state.collapsed && (movement == Movement.ClusterBack || movement == Movement.ClusterForward)) {
            val end = if (movement == Movement.ClusterBack) state.start else state.end
            setSelection(end, end)
            return@guarded
        }
        val from = state.position(state.focus)
        val asked = if (vertical) {
            val kept = column ?: deck.caret(target, from, state.upstream).column
            column = kept
            if (movement is Movement.LineUp) Movement.LineUp(kept) else Movement.LineDown(kept)
        } else {
            column = null
            movement
        }
        val (to, upstream) = deck.move(target, from, state.upstream, asked)
        val offset = state.offset(to)
        val keptColumn = column
        setSelection(if (extend) state.anchor else offset, offset, upstream)
        column = keptColumn
    }

    /** Bold, italic, underline, size or colour, over the selection or the word at the caret, else for what comes next. */
    fun style(change: RunChange) = guarded {
        finishComposing()
        val range = if (state.collapsed) wordInside(state.focus) else state.start until state.end
        if (range == null) {
            pending = pending?.then(change) ?: change
            return@guarded
        }
        setStyle(range.first, range.last + 1, change)
    }

    /** The word the caret is within, not at either edge of. */
    private fun wordInside(offset: Int): IntRange? =
        wordAround(offset)?.takeIf { offset > it.first && offset <= it.last }

    private fun setStyle(start: Int, end: Int, change: RunChange) {
        val changes = deck.setRunStyle(target, state.position(start), state.position(end), change)
        refresh()
        onChanges(changes)
    }

    private fun applyPending(start: Int, end: Int) {
        val change = pending ?: return
        if (end <= start) return
        pending = null
        setStyle(start, end, change)
    }

    fun align(align: Align) = guarded {
        finishComposing()
        val changes = deck.setAlignment(target, state.position(state.start), state.position(state.end), align)
        refresh()
        onChanges(changes)
    }

    /**
     * Reads the body again after an undo or redo, which may have moved the caret; [at] is where the engine says it
     * now stands, when that is in this body.
     */
    fun reload(at: Position?) {
        refresh(composing = null)
        at?.let {
            val offset = state.offset(it)
            setSelection(offset, offset)
        }
        column = null
    }

    private fun normalized(text: String) = text.replace("\r\n", "\n").replace('\r', '\n')
}

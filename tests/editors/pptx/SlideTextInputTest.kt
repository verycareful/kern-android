// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.Target
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What a keyboard does to the text of a slide through the input connection, and what it reads back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlideTextInputTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var deck: FakeSlidesDeck
    private lateinit var host: Host
    private lateinit var connection: InputConnection

    /** The input side of the editor alone, over a fake deck. */
    private class Host(private val deck: FakeSlidesDeck) : SlideInput {
        override var editor: SlideTextEditor? = null

        fun open(offset: Int, upstream: Boolean = false) {
            val target = Target(256, TEXT_SHAPE)
            editor = SlideTextEditor(deck, target, Position(0, offset), upstream) {}
        }

        override fun perform(change: SlideTextEditor.() -> Unit): Boolean = editor?.let { it.change(); true } == true
        override fun key(event: KeyEvent): Boolean = false
        override fun cut() = Unit
        override fun copy() = Unit
        override fun paste() = Unit
    }

    @Before
    fun open() {
        deck = FakeSlidesDeck(File(temp.root, "deck.pptx"), listOf("Hello world"))
        host = Host(deck)
        host.open(11)
        val view = SlideInputView(app).apply { input = host }
        connection = view.onCreateInputConnection(EditorInfo())!!
    }

    private val state get() = host.editor!!.state

    @Test
    fun composition_from_the_keyboard_commits_once() {
        connection.setComposingText(" t", 1)
        connection.setComposingText(" th", 1)
        connection.setComposingText(" the", 1)
        assertEquals("Hello world the", deck.text())
        assertEquals(11 until 15, state.composing)
        connection.commitText(" there", 1)
        assertEquals("Hello world there", deck.text())
        assertNull(state.composing)
        assertEquals(17, state.focus)
        assertEquals(1, deck.commits)
        // One composition is one step of undo.
        deck.undo()
        assertEquals("Hello world", deck.text())
    }

    @Test
    fun a_suggestion_replaces_the_word_the_keyboard_took_up_again() {
        connection.setComposingRegion(6, 11)
        connection.setComposingText("there", 1)
        connection.finishComposingText()
        assertEquals("Hello there", deck.text())
    }

    @Test
    fun deleting_around_the_caret_from_the_keyboard() {
        connection.setSelection(5, 5)
        connection.deleteSurroundingText(2, 3)
        assertEquals("Helrld", deck.text())
        assertEquals(3, state.focus)
        assertEquals("Hel", connection.getTextBeforeCursor(10, 0).toString())
        assertEquals("rld", connection.getTextAfterCursor(10, 0).toString())
    }

    @Test
    fun deleting_never_splits_a_pair_of_units() {
        connection.commitText(" 😀", 1)
        connection.deleteSurroundingText(1, 0)
        assertEquals("Hello world ", deck.text())
        connection.commitText("😀", 1)
        connection.deleteSurroundingTextInCodePoints(1, 0)
        assertEquals("Hello world ", deck.text())
    }

    @Test
    fun a_new_line_starts_a_paragraph_and_backspace_joins_it_again() {
        connection.setSelection(5, 5)
        connection.commitText("\n", 1)
        assertEquals("Hello\n world", deck.text())
        assertEquals(6, state.focus)
        connection.deleteSurroundingText(1, 0)
        assertEquals("Hello world", deck.text())
    }

    @Test
    fun the_keyboard_sees_the_selection_and_the_whole_text() {
        connection.setSelection(0, 5)
        assertEquals("Hello", connection.getSelectedText(0).toString())
        val extracted = connection.getExtractedText(null, 0)!!
        assertEquals("Hello world", extracted.text.toString())
        assertEquals(0, extracted.selectionStart)
        assertEquals(5, extracted.selectionEnd)
    }

    @Test
    fun the_keyboard_is_told_what_kind_of_text_it_types() {
        val view = SlideInputView(app).apply { input = host }
        val info = EditorInfo()
        assertNotNull(view.onCreateInputConnection(info))
        assertEquals(11, info.initialSelStart)
        assertEquals(EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI, info.imeOptions)
        host.editor = null
        assertNull(view.onCreateInputConnection(EditorInfo()))
    }

    @Test
    fun a_format_asked_at_the_caret_goes_to_the_word_typed_next() {
        host.editor!!.style(dev.kern.slidesbridge.RunChange(bold = true))
        assertEquals(emptyList<Any>(), deck.styles)
        connection.setComposingText(" no", 1)
        connection.setComposingText(" now", 1)
        connection.finishComposingText()
        assertEquals(1, deck.styles.size)
        assertEquals(Position(0, 11), deck.styles[0].first)
        assertEquals(Position(0, 15), deck.styles[0].second)
    }

    @Test
    fun a_format_at_the_middle_of_a_word_takes_the_whole_word() {
        connection.setSelection(8, 8)
        host.editor!!.style(dev.kern.slidesbridge.RunChange(italic = true))
        assertEquals(Position(0, 6), deck.styles.single().first)
        assertEquals(Position(0, 11), deck.styles.single().second)
    }

    @Test
    fun selecting_a_word_takes_its_letters_only() {
        host.editor!!.selectWord(2)
        assertEquals("Hello", state.selected)
        host.editor!!.selectWord(8)
        assertEquals("world", state.selected)
    }
}

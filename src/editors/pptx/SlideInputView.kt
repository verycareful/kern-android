// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/** What the slide's input view and its connection drive: the text being typed into, and the keys and menu commands. */
interface SlideInput {
    /** The body being typed into, or null when none is. */
    val editor: SlideTextEditor?

    /** Runs a change on the body being typed into; false when there is none or the engine refused it. */
    fun perform(change: SlideTextEditor.() -> Unit): Boolean

    /** A key from a hardware keyboard or an input method; false when it means nothing here. */
    fun key(event: KeyEvent): Boolean

    fun cut()

    fun copy()

    fun paste()
}

/**
 * The invisible view the keyboard types into. A slide is drawn as pictures, so there is no text field to give an input
 * method: this view speaks for the body being typed into instead.
 */
class SlideInputView(context: Context) : View(context) {

    var input: SlideInput? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = input?.editor != null

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val host = input ?: return null
        val editor = host.editor ?: return null
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        // The slide stays on screen while typing: no full screen keyboard with a text box of its own.
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        outAttrs.initialSelStart = editor.state.start
        outAttrs.initialSelEnd = editor.state.end
        outAttrs.initialCapsMode = TextUtils.getCapsMode(editor.state.text, editor.state.start, outAttrs.inputType)
        return SlideInputConnection(this, host)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        input?.key(event) == true || super.onKeyDown(keyCode, event)

    /**
     * Shows the keyboard for the body being typed into; [restart] starts the input method over, after another body
     * became the one typed into.
     */
    fun showKeyboard(restart: Boolean) {
        requestFocus()
        // Posted, so the input method serves this view by the time it is asked.
        post {
            if (restart) imm()?.restartInput(this)
            imm()?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun hideKeyboard() {
        imm()?.hideSoftInputFromWindow(windowToken, 0)
    }

    /** Tells the input method where the selection and composing range now are. */
    fun reportSelection() {
        val state = input?.editor?.state ?: return
        val composing = state.composing
        imm()?.updateSelection(
            this,
            state.start,
            state.end,
            composing?.first ?: -1,
            composing?.let { it.last + 1 } ?: -1,
        )
    }

    private fun imm() = context.getSystemService(InputMethodManager::class.java)
}

/** The body being typed into as an input method sees it. Every change goes through [SlideInput.perform]. */
internal class SlideInputConnection(view: View, private val host: SlideInput) : BaseInputConnection(view, false) {

    private val state get() = host.editor?.state

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
        val state = state ?: return ""
        return state.text.substring((state.start - n.coerceAtLeast(0)).coerceAtLeast(0), state.start)
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
        val state = state ?: return ""
        return state.text.substring(state.end, (state.end + n.coerceAtLeast(0)).coerceAtMost(state.text.length))
    }

    override fun getSelectedText(flags: Int): CharSequence? = state?.takeUnless { it.collapsed }?.selected

    override fun getCursorCapsMode(reqModes: Int): Int {
        val state = state ?: return 0
        return TextUtils.getCapsMode(state.text, state.start, reqModes)
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        val state = state ?: return null
        return ExtractedText().apply {
            text = state.text
            startOffset = 0
            selectionStart = state.start
            selectionEnd = state.end
        }
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean =
        host.perform { commitText(text.toString(), newCursorPosition) }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean =
        host.perform { setComposingText(text.toString(), newCursorPosition) }

    override fun setComposingRegion(start: Int, end: Int): Boolean = host.perform { setComposingRegion(start, end) }

    override fun finishComposingText(): Boolean = host.perform { finishComposing() }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        host.perform { deleteSurrounding(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
        host.perform { deleteSurroundingCodePoints(beforeLength, afterLength) }

    override fun setSelection(start: Int, end: Int): Boolean = host.perform { setSelection(start, end) }

    // The corrected word itself arrives through commitText.
    override fun commitCorrection(correctionInfo: CorrectionInfo?): Boolean = true

    override fun commitCompletion(text: CompletionInfo?): Boolean {
        val chosen = text?.text ?: return false
        return commitText(chosen, 1)
    }

    override fun performEditorAction(editorAction: Int): Boolean = commitText("\n", 1)

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) host.key(event)
        return true
    }

    override fun performContextMenuAction(id: Int): Boolean {
        when (id) {
            android.R.id.selectAll -> return host.perform { selectAll() }
            android.R.id.cut -> host.cut()
            android.R.id.copy -> host.copy()
            android.R.id.paste, android.R.id.pasteAsPlainText -> host.paste()
            else -> return false
        }
        return true
    }

    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean = false

    override fun performPrivateCommand(action: String?, data: Bundle?): Boolean = false
}

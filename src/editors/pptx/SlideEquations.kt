// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.Equation
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.Target

internal interface EquationHost {
    fun typingTarget(): Target?

    fun caret(): Position?

    fun startTextBox()

    /** Stops typing into the text box made for the equation, before it is taken back. */
    fun endTextBox()

    fun equationsIn(target: Target): List<Equation>

    /** Makes [edit]; why it was refused, or null when it was made. */
    fun put(edit: SlideEdit): String?

    fun takeBack()
}

/**
 * The equation in the field. It is drawn on the slide while it is typed: each form that parses replaces the one drawn
 * before, so keeping it leaves one step of undo and giving it up leaves none. A form that does not parse stays in the
 * field and is not applied.
 */
class SlideEquations internal constructor(private val host: EquationHost) {

    var text by mutableStateOf("")
        private set
    var display by mutableStateOf(false)
        private set

    /** Why the text in the field is not drawn. */
    var refused by mutableStateOf<String?>(null)
        private set

    private var target: Target? = null
    private var at = Position(0, 0)
    private var new = true
    private var drawn = false
    private var madeBox = false

    /** Whether the slide shows what the field holds. */
    private var applied = false

    /** Opens the field on the equation beside the caret, or on a new one there, in a new text box when nothing is typed into. */
    fun open() {
        madeBox = host.typingTarget() == null
        if (madeBox) host.startTextBox()
        target = host.typingTarget()
        val caret = host.caret() ?: Position(0, 0)
        val beside = target?.let { host.equationsIn(it) }.orEmpty()
            .firstOrNull { it.paragraph == caret.paragraph && caret.offset - it.offset in 0..1 }
        at = beside?.let { Position(it.paragraph, it.offset) } ?: caret
        new = beside == null
        text = beside?.linear.orEmpty()
        display = beside?.display ?: false
        refused = null
        drawn = false
        applied = beside != null
    }

    fun write(linear: String) {
        text = linear
        redraw()
    }

    fun setOwnLine(value: Boolean) {
        display = value
        redraw()
    }

    private fun redraw() {
        val into = target ?: return
        applied = false
        if (drawn) {
            host.takeBack()
            drawn = false
        }
        refused = null
        if (text.isBlank()) return
        refused = host.put(SlideEdit.PutEquation(into, at, text, display, new))
        drawn = refused == null
        applied = drawn
    }

    /** Keeps what is drawn; false, changing nothing, while the field holds what cannot be drawn. */
    fun keep(): Boolean {
        if (!applied) return false
        drawn = false
        madeBox = false
        return true
    }

    /** Gives up what was drawn since the field opened, with the text box made for it. */
    fun leave() {
        if (drawn) host.takeBack()
        if (madeBox) {
            host.endTextBox()
            host.takeBack()
        }
        drawn = false
        madeBox = false
        target = null
    }
}

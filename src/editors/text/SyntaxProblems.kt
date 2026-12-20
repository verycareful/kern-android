// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.markdownbridge.KernkraftMarkdown

/**
 * A syntax error of a JSON, TOML, YAML or XML file as the notice above the editor lists
 * it: its line and kernkraft's message, inside a sentence in the app's language that
 * names the format.
 */
object SyntaxProblems {

    fun line(format: String, error: KernkraftMarkdown.SyntaxError, text: CharSequence): UiText =
        uiText(
            R.string.md_problem_line,
            lineOf(text, error.from),
            uiText(R.string.text_syntax_error, format.uppercase(), uiVerbatim(error.message)),
        )

    /** The line (counted from 1) that char [offset] of [text] is on. */
    fun lineOf(text: CharSequence, offset: Int): Int {
        val end = offset.coerceIn(0, text.length)
        var line = 1
        for (i in 0 until end) if (text[i] == '\n') line++
        return line
    }
}

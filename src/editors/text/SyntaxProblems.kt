// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.markdownbridge.KernkraftMarkdown

/**
 * A syntax error as the notice above the editor lists it: for a JSON, TOML, YAML or XML file,
 * its line and kernkraft's message inside a sentence in the app's language that names the
 * format; for code, its line and what is missing or unexpected there.
 */
object SyntaxProblems {

    /** [error], on [line] (counted from 1) of the text that was checked. */
    fun line(format: String, error: KernkraftMarkdown.SyntaxError, line: Int): UiText =
        uiText(
            R.string.md_problem_line,
            line,
            uiText(R.string.text_syntax_error, format.uppercase(), uiVerbatim(error.message)),
        )

    /**
     * A syntax error kernkraft found in code, on [line] (counted from 1), worded in the app's language.
     * The symbol is left-to-right isolated text, so a bracket keeps its own shape in a right-to-left
     * language instead of being drawn mirrored.
     */
    fun codeLine(error: KernkraftMarkdown.CodeError, line: Int): UiText =
        uiText(
            R.string.md_problem_line,
            line,
            uiText(
                if (error.missing) R.string.text_code_missing else R.string.text_code_unexpected,
                uiVerbatim("\u2066${error.symbol}\u2069"),
            ),
        )

    /** The line (counted from 1) of each of [offsets] in [text], in one pass over it. */
    fun linesOf(text: CharSequence, offsets: List<Int>): List<Int> {
        val lines = IntArray(offsets.size)
        var at = 0
        var line = 1
        for (i in offsets.indices.sortedBy { offsets[it] }) {
            val end = offsets[i].coerceIn(0, text.length)
            while (at < end) {
                if (text[at] == '\n') line++
                at++
            }
            lines[i] = line
        }
        return lines.toList()
    }

    /** The line (counted from 1) that char [offset] of [text] is on. */
    fun lineOf(text: CharSequence, offset: Int): Int {
        val end = offset.coerceIn(0, text.length)
        var line = 1
        for (i in 0 until end) if (text[i] == '\n') line++
        return line
    }
}

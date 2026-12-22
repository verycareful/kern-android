// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.markdownbridge.KernkraftMarkdown
import org.junit.Assert.assertEquals
import org.junit.Test

/** A syntax error in the notice above the editor: its line, the format and kernkraft's message. */
class SyntaxProblemsTest {

    @Test
    fun anError_namesItsLine_theFormat_andTheMessage() {
        val error = KernkraftMarkdown.SyntaxError(9, 10, "expected a value")
        val line = SyntaxProblems.line("json", error, 2)
        assertEquals(
            UiText.Res(
                R.string.md_problem_line,
                listOf(2, UiText.Res(R.string.text_syntax_error, listOf("JSON", UiText.Verbatim("expected a value")))),
            ),
            line,
        )
    }

    @Test
    fun aCodeSymbol_isLeftToRightIsolated_soABracketIsNotMirrored() {
        val error = KernkraftMarkdown.CodeError(20, 20, missing = true, symbol = "}")
        assertEquals(
            UiText.Res(
                R.string.md_problem_line,
                listOf(3, UiText.Res(R.string.text_code_missing, listOf(UiText.Verbatim("\u2066}\u2069")))),
            ),
            SyntaxProblems.codeLine(error, 3),
        )
    }

    @Test
    fun lines_countFromOne_inAnyOrder_andAnOffsetPastTheEndIsOnTheLastLine() {
        assertEquals(listOf(4, 1, 2, 5, 3, 2), SyntaxProblems.linesOf("a\nbb\n\nccc\n", listOf(9, 0, 3, 99, 5, 2)))
    }
}

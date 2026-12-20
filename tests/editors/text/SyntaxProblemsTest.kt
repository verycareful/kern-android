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
        val text = "{\n  \"a\": ,\n}\n"
        val error = KernkraftMarkdown.SyntaxError(9, 10, "expected a value")
        val line = SyntaxProblems.line("json", error, SyntaxProblems.lineOf(text, error.from))
        assertEquals(
            UiText.Res(
                R.string.md_problem_line,
                listOf(2, UiText.Res(R.string.text_syntax_error, listOf("JSON", UiText.Verbatim("expected a value")))),
            ),
            line,
        )
    }

    @Test
    fun lines_countFromOne_andAnOffsetPastTheEndIsOnTheLastLine() {
        assertEquals(1, SyntaxProblems.lineOf("abc", 0))
        assertEquals(2, SyntaxProblems.lineOf("a\nb", 2))
        assertEquals(3, SyntaxProblems.lineOf("a\nb\n", 99))
    }

    @Test
    fun linesOfSeveralOffsets_matchEachOnItsOwn_inAnyOrder() {
        val text = "a\nbb\n\nccc\n"
        val offsets = listOf(9, 0, 3, 99, 5, 2)
        assertEquals(offsets.map { SyntaxProblems.lineOf(text, it) }, SyntaxProblems.linesOf(text, offsets))
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.markdown

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.markdownbridge.KernkraftMarkdown.Problem
import org.junit.Assert.assertEquals
import org.junit.Test

/** The problem notice: kernkraft's and the page's problems by line, each worded from its kind. */
class MarkdownProblemsTest {

    @Test
    fun rendererAndPageProblems_comeByLine_eachOnce() {
        val image = Problem(4..4, "image_missing", "Image not found: a.png")
        val diagram = Problem(2..6, "diagram", "Parse error")
        assertEquals(listOf(diagram, image), MarkdownProblems.merge(listOf(image), listOf(diagram, image)))
    }

    @Test
    fun aLine_namesTheFirstLine_andWhatIsWrong() {
        val line = MarkdownProblems.line(Problem(7..9, "link_missing_file", "Link to a file that does not exist: x.md"))
        assertEquals(UiText.Res(R.string.md_problem_line, listOf(7, UiText.Res(R.string.md_problem_link_missing_file))), line)
    }

    @Test
    fun eachKind_isWordedInTheAppsLanguage_andOnlyLibraryReasonsKeepTheirMessage() {
        fun text(kind: String) = MarkdownProblems.text(Problem(1..1, kind, "reason"))
        assertEquals(UiText.Res(R.string.md_problem_image_missing), text("image_missing"))
        assertEquals(UiText.Res(R.string.md_image_offline), text("image_remote"))
        assertEquals(UiText.Res(R.string.md_problem_image_type), text("image_type"))
        assertEquals(UiText.Res(R.string.md_problem_image_too_large), text("image_too_large"))
        assertEquals(UiText.Res(R.string.md_problem_link_missing_heading), text("link_missing_heading"))
        assertEquals(UiText.Res(R.string.md_problem_front_matter, listOf(UiText.Verbatim("reason"))), text("front_matter"))
        assertEquals(UiText.Res(R.string.md_problem_math, listOf(UiText.Verbatim("reason"))), text("math"))
        assertEquals(UiText.Res(R.string.md_problem_diagram, listOf(UiText.Verbatim("reason"))), text("diagram"))
        assertEquals(UiText.Verbatim("reason"), text("something_new"))
    }
}

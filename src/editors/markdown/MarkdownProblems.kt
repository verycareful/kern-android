// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.markdown

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.markdownbridge.KernkraftMarkdown

/**
 * The problems of a Markdown document as the notice above the preview lists them:
 * kernkraft's (images, links, front matter) and the page's (maths, diagrams), in the
 * order of their lines, each worded from its kind in the app's language. kernkraft's
 * own message is English; it is shown only where the reason comes from a library
 * (front matter, maths, diagrams), and for a kind this version does not know.
 */
object MarkdownProblems {

    /** [renderer] and [page] together, by first line; a problem both report is listed once. */
    fun merge(renderer: List<KernkraftMarkdown.Problem>, page: List<KernkraftMarkdown.Problem>): List<KernkraftMarkdown.Problem> =
        (renderer + page).distinct().sortedBy { it.lines.first }

    /** The notice's line for [problem]: its first line in the document and what is wrong there. */
    fun line(problem: KernkraftMarkdown.Problem): UiText = uiText(R.string.md_problem_line, problem.lines.first, text(problem))

    fun text(problem: KernkraftMarkdown.Problem): UiText = when (problem.kind) {
        "image_missing" -> uiText(R.string.md_problem_image_missing)
        "image_remote" -> uiText(R.string.md_image_offline)
        "image_type" -> uiText(R.string.md_problem_image_type)
        "image_too_large" -> uiText(R.string.md_problem_image_too_large)
        "link_missing_file" -> uiText(R.string.md_problem_link_missing_file)
        "link_missing_heading" -> uiText(R.string.md_problem_link_missing_heading)
        "front_matter" -> uiText(R.string.md_problem_front_matter, uiVerbatim(problem.message))
        "math" -> uiText(R.string.md_problem_math, uiVerbatim(problem.message))
        "diagram" -> uiText(R.string.md_problem_diagram, uiVerbatim(problem.message))
        else -> uiVerbatim(problem.message)
    }
}

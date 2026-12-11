package dev.kern.shared.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * App text is never cut short with an ellipsis: one line of it goes through [ScrollingText], so a translation
 * longer than its space stays readable. Only text that belongs to a document may end in an ellipsis, as a
 * spreadsheet cell does; each such site is named in [ALLOWED] with a reason.
 */
class ScrollingTextTest {

    @Test
    fun only_document_text_ends_in_an_ellipsis() {
        val found = File("src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (ELLIPSIS in line) "${file.invariantSeparatorsPath}:${index + 1}" else null
                }
            }
            .groupingBy { it.substringBefore(':') }
            .eachCount()
        assertEquals(ALLOWED.mapValues { it.value.first }, found)
    }

    private companion object {
        const val ELLIPSIS = "TextOverflow.Ellipsis"

        /** File -> (number of ellipsis sites, why the text there may be cut short). */
        val ALLOWED = mapOf(
            "src/shared/ui/GridEditorScreen.kt" to (1 to "a spreadsheet or CSV cell shows what fits its column"),
            "src/editors/pptx/PptSlideDecorations.kt" to
                (2 to "a slide table cell, and the label drawn inside a slide shape, are bounded by the slide's layout"),
        )
    }
}

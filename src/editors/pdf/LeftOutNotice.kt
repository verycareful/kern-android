package dev.kern.editors.pdf

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.pdfbridge.PdfLeftOut
import dev.kern.pdfbridge.PdfLeftOutKind

/** The notice that says which text the engine did not draw in the pages of a document. */
object LeftOutNotice {

    /**
     * One line to a font and reason, in the order the pages list them, under a title; null when no page left
     * anything out. [byPage] holds each page's list from its latest picture, so a page drawn again replaces its
     * own entries and a font used on many pages is named once.
     */
    fun of(byPage: Map<Int, List<PdfLeftOut>>): UiText? {
        val lines = byPage.entries.sortedBy { it.key }.flatMap { it.value }.distinct().map(::line)
        if (lines.isEmpty()) return null
        return UiText.Lines(listOf(uiText(R.string.pdf_left_out_title)) + lines)
    }

    private fun line(leftOut: PdfLeftOut): UiText = when (val kind = leftOut.kind) {
        PdfLeftOutKind.FontUnavailable -> uiText(R.string.pdf_left_out_font_unavailable, leftOut.font)
        PdfLeftOutKind.GlyphMissing -> uiText(R.string.pdf_left_out_glyph_missing, leftOut.font)
        is PdfLeftOutKind.Other -> uiText(R.string.pdf_left_out_other, leftOut.font, uiVerbatim(kind.name))
    }
}

package dev.kern.editors.pdf

import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.pdfbridge.PdfLeftOut
import dev.kern.pdfbridge.PdfLeftOutKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The notice that names the text of a PDF the engine did not draw. */
class LeftOutNoticeTest {

    private val gone = PdfLeftOut(PdfLeftOutKind.FontUnavailable, "F1")
    private val letters = PdfLeftOut(PdfLeftOutKind.GlyphMissing, "F2")

    private fun notice(vararg lines: UiText) = UiText.Lines(listOf(uiText(R.string.pdf_left_out_title)) + lines)

    @Test
    fun pages_that_left_nothing_out_give_no_notice() {
        assertNull(LeftOutNotice.of(emptyMap()))
        assertNull(LeftOutNotice.of(mapOf(0 to emptyList(), 1 to emptyList())))
    }

    @Test
    fun a_font_used_on_many_pages_is_named_once() {
        assertEquals(
            notice(uiText(R.string.pdf_left_out_font_unavailable, "F1")),
            LeftOutNotice.of(mapOf(0 to listOf(gone), 3 to listOf(gone))),
        )
    }

    @Test
    fun lines_follow_the_pages_and_each_reason_has_its_own_wording() {
        val unknown = PdfLeftOut(PdfLeftOutKind.Other("something_new"), "F3")
        assertEquals(
            notice(
                uiText(R.string.pdf_left_out_glyph_missing, "F2"),
                uiText(R.string.pdf_left_out_font_unavailable, "F1"),
                uiText(R.string.pdf_left_out_other, "F3", uiVerbatim("something_new")),
            ),
            LeftOutNotice.of(mapOf(5 to listOf(unknown), 1 to listOf(gone), 0 to listOf(letters))),
        )
    }

    @Test
    fun the_same_font_with_two_reasons_has_two_lines() {
        assertEquals(
            notice(
                uiText(R.string.pdf_left_out_font_unavailable, "F1"),
                uiText(R.string.pdf_left_out_glyph_missing, "F1"),
            ),
            LeftOutNotice.of(mapOf(0 to listOf(gone, PdfLeftOut(PdfLeftOutKind.GlyphMissing, "F1")))),
        )
    }
}

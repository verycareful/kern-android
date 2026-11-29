package dev.kern.editors.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.kern.R
import dev.kern.i18n.uiQuantity
import dev.kern.i18n.uiText

/** What find says when some pages of a PDF could not be searched. */
class UnreadPagesMessageTest {

    @Test
    fun one_page_is_named_in_the_singular() {
        val message = PdfEditorViewModel.unreadPagesMessage(1)
        assertEquals(uiQuantity(R.plurals.pdf_find_unread_pages, 1), message.text)
        assertTrue(message.isError)
    }

    @Test
    fun several_pages_are_counted() {
        assertEquals(uiQuantity(R.plurals.pdf_find_unread_pages, 4), PdfEditorViewModel.unreadPagesMessage(4).text)
    }
}

package dev.kern.i18n

import dev.kern.R
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiTextIOExceptionTest {

    private val fallback = uiText(R.string.io_no_reason)

    @Test
    fun a_failure_of_kerns_own_gives_its_text() {
        val text = uiText(R.string.pdf_copy_differs)
        assertEquals(text, UiTextIOException(text).uiReason(fallback))
        assertEquals(text, UiTextException(text, "log").uiReason(fallback))
    }

    @Test
    fun a_message_from_the_system_is_given_word_for_word() {
        assertEquals(uiVerbatim("ENOSPC (No space left on device)"), IOException("ENOSPC (No space left on device)").uiReason(fallback))
    }

    @Test
    fun a_failure_with_no_message_gives_the_fallback_or_null() {
        assertEquals(fallback, IOException().uiReason(fallback))
        assertNull(IOException().uiReasonOrNull())
    }

    @Test
    fun the_log_message_names_the_resource() {
        val text = uiText(R.string.file_open_read_failed, uiVerbatim("content://x"))
        assertEquals(text.toString(), UiTextIOException(text).message)
    }
}

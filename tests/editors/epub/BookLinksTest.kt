// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BookLinksTest {

    private val from = "OEBPS/text/one.xhtml"

    @Test
    fun a_link_is_read_from_the_chapters_own_folder() {
        assertEquals(BookPlace("OEBPS/text/two.xhtml", null), BookLinks.place(from, "two.xhtml"))
        assertEquals(BookPlace("OEBPS/text/two.xhtml", "s 1"), BookLinks.place(from, "./two.xhtml#s%201"))
        assertEquals(BookPlace("OEBPS/notes/a b.xhtml", "n1"), BookLinks.place(from, "../notes/a%20b.xhtml#n1"))
        assertEquals(BookPlace(from, "here"), BookLinks.place(from, "#here"))
    }

    @Test
    fun a_link_out_of_the_book_is_no_place_in_it() {
        assertNull(BookLinks.place(from, "https://example.org/a"))
        assertNull(BookLinks.place(from, "javascript:alert(1)"))
        assertNull(BookLinks.place(from, "//example.org/a"))
        assertNull(BookLinks.place(from, "../../../up.xhtml"))
    }
}

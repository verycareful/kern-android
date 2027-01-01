// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.pdfbridge

import dev.kern.editors.pdf.PageOrder
import dev.kern.editors.pdf.PageSizeChoice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * New PDFs and added pages against the engine itself. Skipped where the library is not on `java.library.path`: build it
 * for this machine with `cargo build -p kernkraft-jni --release` in kernkraft and add its folder to the path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KernkraftPdfNewEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun a_new_pdf_opens_and_takes_another_blank_page() {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftPdf.available)
        val file = File(temp.root, "new.pdf")
        val made = KernkraftPdf.newDocument(PageSizeChoice.A5.width, PageSizeChoice.A5.height, 1, file.path)
        assertEquals(KernkraftPdf.Result.Success(listOf(file.path)), made)

        val session = KernkraftSession.open(file)
        try {
            assertEquals(1, session.pageCount)
            assertEquals(2, session.apply(PageOrder.addAfter(emptySet(), 1)).pageCount)
            assertEquals(1, session.undo().pageCount)
        } finally {
            session.close()
        }
    }
}

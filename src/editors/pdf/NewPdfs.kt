// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pdf

import android.content.Context
import androidx.annotation.StringRes
import dev.kern.R
import dev.kern.browser.NewFileChoice
import dev.kern.i18n.UiTextIOException
import dev.kern.pdfbridge.KernkraftPdf
import java.io.File
import java.util.Locale
import java.util.UUID

/** The paper a new PDF's page can be, upright, in PDF points (1/72 inch). */
enum class PageSizeChoice(@StringRes val labelRes: Int, val width: Double, val height: Double) : NewFileChoice {
    A4(R.string.page_a4, 595.276, 841.89),
    A5(R.string.page_a5, 419.528, 595.276),
    LETTER(R.string.page_letter, 612.0, 792.0),
    LEGAL(R.string.page_legal, 612.0, 1008.0),
    ;

    companion object {
        /** The size offered first: Letter where it is the everyday paper, A4 elsewhere. */
        fun usualFor(locale: Locale): PageSizeChoice = if (locale.country in LETTER_COUNTRIES) LETTER else A4

        private val LETTER_COUNTRIES = setOf("US", "CA")
    }
}

/** New PDFs, made by the engine. */
interface PdfMaker {
    /** Whether one can be made at all. */
    val available: Boolean

    /** The bytes of a new PDF of one blank page. */
    fun make(size: PageSizeChoice): ByteArray
}

class KernkraftPdfMaker(private val context: Context) : PdfMaker {
    override val available: Boolean get() = KernkraftPdf.available

    override fun make(size: PageSizeChoice): ByteArray {
        // The engine writes only a file that is not there yet.
        val file = File(context.cacheDir, "new-pdf-${UUID.randomUUID()}.pdf")
        return try {
            when (val made = KernkraftPdf.newDocument(size.width, size.height, 1, file.path)) {
                is KernkraftPdf.Result.Failure -> throw UiTextIOException(made.message)
                is KernkraftPdf.Result.Success -> file.readBytes()
            }
        } finally {
            file.delete()
        }
    }
}

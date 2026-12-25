// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import android.content.Context
import dev.kern.R
import dev.kern.browser.NewFileChoice
import dev.kern.epubbridge.BookException
import dev.kern.epubbridge.KernkraftBook
import dev.kern.epubbridge.KernkraftEpub
import dev.kern.i18n.AppLocale
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import java.io.File
import java.util.UUID

/** What a new book says of itself. [language] is a BCP 47 tag. */
data class BookChoice(val title: String, val author: String, val language: String) : NewFileChoice

/** New books, made by the engine. */
interface BookMaker {
    /** Whether one can be made at all. */
    val available: Boolean

    /** The bytes of a new book of one empty chapter. */
    fun make(choice: BookChoice): ByteArray
}

class KernkraftBookMaker(private val context: Context) : BookMaker {
    override val available: Boolean get() = KernkraftEpub.available

    override fun make(choice: BookChoice): ByteArray {
        // The engine writes only a file that is not there yet.
        val file = File(context.cacheDir, "new-book-${UUID.randomUUID()}.epub")
        val firstChapter = AppLocale.localized(context).getString(R.string.epub_chapter_n, 1)
        return try {
            KernkraftBook.create(file.path, choice.title, choice.author, choice.language, firstChapter)
            file.readBytes()
        } catch (e: BookException) {
            throw UiTextIOException(e.message?.let(::uiVerbatim) ?: uiText(R.string.open_failed_epub))
        } finally {
            file.delete()
        }
    }
}

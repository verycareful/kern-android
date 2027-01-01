// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import dev.kern.R
import dev.kern.epubbridge.Book
import dev.kern.epubbridge.KernkraftBook
import dev.kern.epubbridge.KernkraftEpub
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.shared.io.Words
import java.io.File

/** Opens the book in a plain file. */
fun interface BookOpener {
    fun open(file: File): Book
}

/** Opens books with the engine in `libkernkraft_jni.so`. */
class KernkraftBookOpener : BookOpener {
    override fun open(file: File): Book {
        if (!KernkraftEpub.available) throw UiTextIOException(uiText(R.string.epub_engine_missing))
        return KernkraftBook.open(file.path)
    }
}

/** What the book editor says of its working copy. */
internal val BOOK_WORDS = Words(R.string.slides_changed_outside, R.string.slides_write_differs, R.string.epub_folder_failed)

/** The name of the working copy of a book. */
internal const val BOOK_FILE = "book.epub"

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import android.net.Uri

/** A place in a book: a chapter's file and, where named, the id of an element in it. */
internal data class BookPlace(val path: String, val anchor: String?)

/** Where a link of a book leads, when it leads into the book itself. */
internal object BookLinks {
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    /** The place [link] names when read from the chapter file [from], or null when it leads out of the book. */
    fun place(from: String, link: String): BookPlace? {
        if (link.startsWith("//") || SCHEME.containsMatchIn(link)) return null
        val anchor = Uri.decode(link.substringAfter('#', "")).takeIf { it.isNotEmpty() }
        val file = Uri.decode(link.substringBefore('#').substringBefore('?'))
        if (file.isEmpty()) return BookPlace(from, anchor)
        val parts = if (file.startsWith("/")) ArrayList() else ArrayList(from.split('/').dropLast(1))
        for (part in file.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.removeLastOrNull() == null) return null
                else -> parts.add(part)
            }
        }
        return BookPlace(parts.joinToString("/"), anchor)
    }
}

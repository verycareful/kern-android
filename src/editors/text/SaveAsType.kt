// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.webkit.MimeTypeMap

/**
 * The type "Save as" gives the system for a text file. The system adds the type's own extension to a
 * name whose extension it does not map to that type, so `main.rs` asked for as plain text is saved
 * as `main.rs.txt`. Asked for as plain bytes, a file keeps its name whatever it is.
 */
internal object SaveAsType {
    private const val BYTES = "application/octet-stream"

    /** The type the system maps [fileName] to when that is a type of text, else plain bytes. */
    fun of(fileName: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase())
            ?.takeIf { it.startsWith("text/") } ?: BYTES
}

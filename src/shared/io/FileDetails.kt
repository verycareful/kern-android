// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.io

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File

/** What File Info shows. A value the provider of the file does not give is null. */
data class FileDetails(
    val name: String,
    val mimeType: String?,
    val size: Long?,
    val modified: Long?,
    val folder: String?,
)

/** Reads the details of the file at [uri]. Call it off the main thread. */
fun fileDetails(context: Context, uri: Uri): FileDetails {
    val name = DocumentIo.displayName(context, uri)
    val folder = DocumentIo.localFile(uri)?.parent
    if (uri.scheme == "file") {
        val file = uri.path?.let(::File)?.takeIf { it.isFile }
        return FileDetails(name, null, file?.length(), file?.lastModified()?.takeIf { it > 0 }, folder)
    }
    var size: Long? = null
    var modified: Long? = null
    // A provider may refuse the query or lack a column; what it does not give is left out.
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use
            fun number(column: String): Long? {
                val index = cursor.getColumnIndex(column)
                return if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
            }
            size = number(OpenableColumns.SIZE)?.takeIf { it >= 0 }
            modified = number(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.takeIf { it > 0 }
        }
    }
    return FileDetails(name, context.contentResolver.getType(uri), size, modified, folder)
}

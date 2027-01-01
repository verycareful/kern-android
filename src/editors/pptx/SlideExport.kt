// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dev.kern.R
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.shared.io.ContentDocumentTarget
import dev.kern.shared.io.DocumentTarget
import dev.kern.slidesbridge.PdfOptions
import java.io.File
import java.io.OutputStream
import java.util.UUID

/** A kind of picture a slide is exported as. */
enum class PictureKind(val extension: String, val mimeType: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
}

/** What the user asked to export: the deck as a PDF, or slides as pictures. */
sealed interface ExportChoice {
    data class Pdf(val options: PdfOptions) : ExportChoice

    /** The slides with the ids [slides], each [width] pixels across. */
    data class Pictures(val slides: List<Int>, val kind: PictureKind, val width: Int) : ExportChoice
}

/** A folder the user picked for several pictures. */
interface ExportFolder {
    /** The files already in it, by their names in lower case. */
    fun existing(): Map<String, DocumentTarget>

    fun create(name: String, mimeType: String): DocumentTarget
}

/** The folder behind a tree address from the system's folder picker. */
class TreeExportFolder(private val context: Context, private val tree: Uri) : ExportFolder {

    private val folder: Uri
        get() = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override fun existing(): Map<String, DocumentTarget> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val found = mutableMapOf<String, DocumentTarget>()
        val rows = context.contentResolver.query(children, columns, null, null, null) ?: throw unreadable()
        rows.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val document = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(1))
                found[name.lowercase()] = ContentDocumentTarget.forUri(context, document)
            }
        }
        return found
    }

    override fun create(name: String, mimeType: String): DocumentTarget {
        val made = DocumentsContract.createDocument(context.contentResolver, folder, mimeType, name) ?: throw unreadable()
        return ContentDocumentTarget.forUri(context, made)
    }

    private fun unreadable() = UiTextIOException(uiText(R.string.slides_export_failed))
}

/** Files of the folder that an export would write over, waiting for the user's word. */
class ReplaceQuestion(val count: Int, val answer: (Boolean) -> Unit)

private val RANGE = Regex("""(\d+)(?:\s*-\s*(\d+))?""")

/**
 * The indices of the slides [text] names, as a print dialog writes them (`1-3, 5`), in order and once each. Null where
 * it is not such a list or names a slide the deck does not have; empty text names every slide.
 */
fun slideIndices(text: String, count: Int): List<Int>? {
    if (text.isBlank()) return (0 until count).toList()
    val wanted = sortedSetOf<Int>()
    for (part in text.split(',')) {
        val (from, to) = RANGE.matchEntire(part.trim())?.destructured ?: return null
        val first = from.toIntOrNull() ?: return null
        val last = if (to.isEmpty()) first else to.toIntOrNull() ?: return null
        if (first < 1 || last > count || first > last) return null
        wanted.addAll(first - 1 until last)
    }
    return wanted.toList()
}

/**
 * The deck as a PDF for one print job: written where only Kern reads it, handed over and removed. [job] names the
 * engine's work on it, to cancel it.
 */
class PrintCopy(private val folder: File, val job: Long, private val export: (File) -> Unit) {
    fun writeTo(out: OutputStream) {
        val file = File(folder, "print-${UUID.randomUUID()}.pdf")
        try {
            export(file)
            file.inputStream().use { it.copyTo(out) }
        } finally {
            file.delete()
        }
    }
}

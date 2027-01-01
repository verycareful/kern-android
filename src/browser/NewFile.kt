// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import androidx.annotation.StringRes
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiReason
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import dev.kern.shared.DocumentFormat
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files

/**
 * A kind of file Create makes, in the order it offers them. [extension] is added to a name that
 * does not end in it. [blank] is the asset a new file starts as; without one it starts empty.
 */
enum class NewFileKind(
    @StringRes val labelRes: Int,
    val extension: String,
    val format: DocumentFormat,
    val blank: String? = null,
) {
    MARKDOWN(R.string.format_markdown, "md", DocumentFormat.MARKDOWN),
    TEXT(R.string.create_text_or_code, "txt", DocumentFormat.TEXT),
    CSV(R.string.format_csv, "csv", DocumentFormat.CSV),
    WORD(R.string.format_word, "docx", DocumentFormat.WORD, "blank/blank.docx"),
    EXCEL(R.string.format_excel, "xlsx", DocumentFormat.EXCEL, "blank/blank.xlsx"),
    /** Made by the slides engine, in the theme chosen. */
    POWERPOINT(R.string.format_powerpoint, "pptx", DocumentFormat.POWERPOINT),
    /** Made by the PDF engine, of one blank page of the size chosen. */
    PDF(R.string.format_pdf, "pdf", DocumentFormat.PDF),
    /** Made by the book engine, with the title, author and language given. */
    EPUB(R.string.format_epub, "epub", DocumentFormat.EPUB),
}

/** What a kind of file asks for besides its name and folder. */
interface NewFileChoice

sealed interface NewFileResult {
    /** [file] is on disk and is opened as [format]. */
    data class Created(val file: File, val format: DocumentFormat) : NewFileResult

    /** No file was made, for [reason]. */
    data class Refused(val reason: UiText) : NewFileResult
}

object NewFile {

    /** The longest file name, in bytes, that Android's storage takes. */
    private const val MAX_NAME_BYTES = 255

    /** The kinds a "Text or code" name may end in that open as text. */
    private val TEXT_ENDINGS = setOf(DocumentFormat.TEXT, DocumentFormat.MARKDOWN, DocumentFormat.CSV)

    /**
     * Makes the file that [typed] names in [folder]. A file that is already there is never
     * replaced or changed: the name is refused. [readBlank] reads the asset of a kind that has one, and [make] writes the
     * contents of a kind the app makes itself.
     */
    fun create(
        kind: NewFileKind,
        folder: File,
        typed: String,
        readBlank: (String) -> ByteArray,
        make: (() -> ByteArray)? = null,
    ): NewFileResult {
        val given = typed.trim()
        if (given.isEmpty() || given == "." || given == "..") return refused(R.string.create_error_empty)
        if ('/' in given || '\u0000' in given) return refused(R.string.create_error_slash)

        val name = fileName(kind, given)
        if (name.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES) return refused(R.string.create_error_too_long)
        val byName = DocumentFormat.fromExtension(name.substringAfterLast('.', ""))
        if (kind == NewFileKind.TEXT && byName != null && byName !in TEXT_ENDINGS) {
            return refused(R.string.create_error_other_kind)
        }
        val format = if (kind == NewFileKind.TEXT) byName ?: DocumentFormat.TEXT else kind.format

        val file = File(folder, name)
        return try {
            // Read first, so that a failure here leaves nothing behind.
            val contents = make?.invoke() ?: kind.blank?.let(readBlank) ?: ByteArray(0)
            if (!folder.isDirectory && !folder.mkdirs()) throw IOException(folder.path)
            // Makes the file only if no file has the name, in one step.
            Files.createFile(file.toPath())
            fill(file, contents)
            NewFileResult.Created(file, format)
        } catch (_: FileAlreadyExistsException) {
            refused(R.string.create_error_taken)
        } catch (e: IOException) {
            failed(e)
        } catch (e: SecurityException) {
            failed(e)
        }
    }

    /** Writes [contents] into [file], which this call of [create] made, and removes it on failure. */
    private fun fill(file: File, contents: ByteArray) {
        var written = false
        try {
            file.writeBytes(contents)
            written = true
        } finally {
            if (!written) file.delete()
        }
    }

    /**
     * The file name for what was [typed]. A "Text or code" name keeps the ending it has; a name
     * without one gets `.txt`. A leading dot names a file such as `.gitignore`, not an ending.
     */
    private fun fileName(kind: NewFileKind, typed: String): String {
        val complete = if (kind == NewFileKind.TEXT) {
            '.' in typed && !typed.endsWith('.')
        } else {
            typed.endsWith(".${kind.extension}", ignoreCase = true) && typed.length > kind.extension.length + 1
        }
        return if (complete) typed else "${typed.removeSuffix(".")}.${kind.extension}"
    }

    private fun refused(@StringRes reason: Int): NewFileResult = NewFileResult.Refused(uiText(reason))

    private fun failed(e: Exception): NewFileResult =
        NewFileResult.Refused(uiText(R.string.create_error_failed, e.uiReason(uiVerbatim(e.javaClass.simpleName))))
}

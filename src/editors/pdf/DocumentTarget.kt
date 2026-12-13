package dev.kern.editors.pdf

import android.content.Context
import android.net.Uri
import dev.kern.R
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** The document a PDF was opened from: where its bytes are read and where saves are written. */
interface DocumentTarget {
    fun openRead(): InputStream

    /** Opens the document so that writes go after its current end. */
    fun openAppend(): OutputStream

    /** Opens the document with its content cleared. */
    fun openTruncate(): OutputStream
}

/** A document that is a plain file. */
open class FileDocumentTarget(private val file: File) : DocumentTarget {
    override fun openRead(): InputStream = FileInputStream(file)
    override fun openAppend(): OutputStream = FileOutputStream(file, true)
    override fun openTruncate(): OutputStream = FileOutputStream(file, false)
}

/** A document behind a content:// address; every access is asked of the provider. */
class ContentDocumentTarget(private val context: Context, private val uri: Uri) : DocumentTarget {
    override fun openRead(): InputStream = context.contentResolver.openInputStream(uri)
        ?: throw UiTextIOException(uiText(R.string.file_open_read_failed, uiVerbatim(uri.toString())))

    override fun openAppend(): OutputStream = context.contentResolver.openOutputStream(uri, "wa")
        ?: throw UiTextIOException(uiText(R.string.file_open_append_failed, uiVerbatim(uri.toString())))

    override fun openTruncate(): OutputStream = context.contentResolver.openOutputStream(uri, "wt")
        ?: throw UiTextIOException(uiText(R.string.file_open_write_failed, uiVerbatim(uri.toString())))

    companion object {
        /** The target for [uri]: a file for file:// addresses, the provider for anything else. */
        fun forUri(context: Context, uri: Uri): DocumentTarget {
            if (uri.scheme == "file") {
                val path = uri.path ?: throw UiTextIOException(uiText(R.string.file_invalid_uri, uiVerbatim(uri.toString())))
                return FileDocumentTarget(File(path))
            }
            return ContentDocumentTarget(context, uri)
        }
    }
}

/** The length and SHA-256 of a document, what tells whether it changed behind Kern's back. */
data class FileStamp(val length: Long, val sha256: String) {
    companion object {
        /** Reads [input] to its end and stamps what it held. */
        fun of(input: InputStream): FileStamp = input.use { stream ->
            val digest = MessageDigest.getInstance(SHA_256)
            var length = 0L
            val buffer = ByteArray(BUFFER_BYTES)
            DigestInputStream(stream, digest).use {
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    length += n
                }
            }
            FileStamp(length, digest.digest().toHex())
        }

        private const val SHA_256 = "SHA-256"
        private const val BUFFER_BYTES = 64 * 1024
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

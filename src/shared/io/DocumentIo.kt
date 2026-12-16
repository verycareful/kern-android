package dev.kern.shared.io

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import dev.kern.R
import dev.kern.i18n.AppLocale
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.i18n.uiVerbatim
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.Reader

/**
 * Reads and writes documents directly at their content:// URI. Kern never copies
 * files into an app folder (see ADR 003); everything is edited in place.
 *
 * Used by every editor. URIs arrive either from an "Open with" intent or from the
 * SAF document picker; both yield a content:// URI the ContentResolver can open.
 */
object DocumentIo {

    /**
     * The document URI an editor route argument names, or null when there is none.
     * The route carries `Uri.encode(uri)` and Navigation decodes path arguments once
     * before handing them over, so the argument is already the URI string. Decoding
     * it again would turn a provider's escapes into syntax (Gmail's `%23` becomes a
     * fragment) and name a URI the caller holds no grant for.
     */
    fun fromRouteArgument(argument: String?): Uri? =
        argument?.takeIf { it.isNotBlank() }?.let(Uri::parse)

    /** Reads the whole document as bytes. Throws an IOException if the URI can't be opened. */
    fun readBytes(context: Context, uri: Uri): ByteArray = open(context, uri).use { it.readBytes() }

    /**
     * Reads the whole document as bytes, refusing one larger than [limit] bytes with a
     * [DocumentTooLargeException] before it is held in memory. The size the file system or
     * the provider reports is checked first, so a large file is refused without reading it.
     * A provider may report no size, or a wrong one, so the read itself also stops after
     * [limit] + 1 bytes.
     */
    fun readBytes(context: Context, uri: Uri, limit: Long): ByteArray {
        require(limit >= 0) { "limit must not be negative" }
        reportedSize(context, uri)?.let { if (it > limit) throw DocumentTooLargeException(limit) }
        return open(context, uri).use { it.readAtMost(limit) }
    }

    private fun open(context: Context, uri: Uri): InputStream {
        // Files from the in-app browser scan arrive as file:// URIs (MANAGE_EXTERNAL_STORAGE);
        // read them directly. SAF content:// URIs go through the resolver.
        if (uri.scheme == "file") return uri.path?.let { File(it).inputStream() } ?: throw invalidUri(uri)
        return context.contentResolver.openInputStream(uri)
            ?: throw UiTextIOException(uiText(R.string.file_open_read_failed, uiVerbatim(uri.toString())))
    }

    /**
     * The size in bytes of the document at [uri] as the file system or its provider reports it,
     * or null when neither reports one.
     */
    private fun reportedSize(context: Context, uri: Uri): Long? {
        if (uri.scheme == "file") return uri.path?.let(::File)?.takeIf { it.isFile }?.length()
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
            }
        }.getOrNull()?.takeIf { it >= 0 }
    }

    /** Reads the stream to its end, failing as soon as it has given more than [limit] bytes. */
    private fun InputStream.readAtMost(limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            total += n
            if (total > limit) throw DocumentTooLargeException(limit)
            out.write(buffer, 0, n)
        }
    }

    private const val READ_BUFFER_BYTES = 64 * 1024

    /** Reads the whole document as UTF-8 text. */
    fun readText(context: Context, uri: Uri): String =
        String(readBytes(context, uri), Charsets.UTF_8)

    /** Overwrites the document with [bytes] (truncating any previous content). */
    fun writeBytes(context: Context, uri: Uri, bytes: ByteArray) {
        if (uri.scheme == "file") {
            uri.path?.let { File(it).writeBytes(bytes) } ?: throw invalidUri(uri)
            return
        }
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: throw UiTextIOException(uiText(R.string.file_open_write_failed, uiVerbatim(uri.toString())))
    }

    private fun invalidUri(uri: Uri) = UiTextIOException(uiText(R.string.file_invalid_uri, uiVerbatim(uri.toString())))

    /** Overwrites the document with [text] as UTF-8. */
    fun writeText(context: Context, uri: Uri, text: String) =
        writeBytes(context, uri, text.toByteArray(Charsets.UTF_8))

    /**
     * The user-facing file name for a URI, falling back to the last path segment, and
     * to the word for a document in the app's language when the URI names no file. A
     * blank name counts as none.
     */
    fun displayName(context: Context, uri: Uri): String {
        if (uri.scheme == "file") return uri.path?.let { File(it).name }.named() ?: unnamed(context)
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx).named()?.let { return it }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/').named() ?: unnamed(context)
    }

    private fun String?.named(): String? = this?.takeIf { it.isNotBlank() }

    /** The word for a document in the app's language, which an editor's Application context does not carry. */
    private fun unnamed(context: Context): String = AppLocale.localized(context).getString(R.string.file_unnamed)

    /**
     * Opens the document as UTF-8 text to be read as a stream, for a reader that does not need
     * it all in memory at once. The caller closes it. Throws an IOException if the URI can't be opened.
     */
    fun openReader(context: Context, uri: Uri): Reader = open(context, uri).bufferedReader(Charsets.UTF_8)

    /**
     * The file on shared storage behind [uri], when one can be named: file:// URIs,
     * and documents from the system's external storage and downloads providers,
     * whose document IDs carry the path. Null for any other provider. Used only to
     * find files next to a document (a Markdown file's images); reading them still
     * needs Kern's storage access.
     */
    fun localFile(uri: Uri): File? {
        if (uri.scheme == "file") return uri.path?.let(::File)
        if (uri.scheme != "content") return null
        val docId = uri.lastPathSegment ?: return null
        return when (uri.authority) {
            EXTERNAL_STORAGE_AUTHORITY -> {
                val volume = docId.substringBefore(':')
                val path = docId.substringAfter(':', "")
                if (volume.equals("primary", ignoreCase = true)) {
                    File(Environment.getExternalStorageDirectory(), path)
                } else {
                    File("/storage/$volume", path)
                }
            }
            DOWNLOADS_AUTHORITY -> docId.takeIf { it.startsWith(RAW_PREFIX) }?.let { File(it.removePrefix(RAW_PREFIX)) }
            else -> null
        }
    }

    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val DOWNLOADS_AUTHORITY = "com.android.providers.downloads.documents"
    private const val RAW_PREFIX = "raw:"

    /**
     * Keeps long-lived read/write access to a picker-provided URI across restarts.
     * Safe to call for "Open with" URIs too; it is a no-op if the grant is not persistable.
     */
    fun tryPersist(context: Context, uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
    }
}

/** A document larger than the [limit] in bytes its reader accepts. */
class DocumentTooLargeException(val limit: Long) : IOException("The document is over $limit bytes")

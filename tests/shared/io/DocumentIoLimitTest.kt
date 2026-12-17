package dev.kern.shared.io

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream

/**
 * A size limited read refuses a document over the limit before holding it in memory: by the
 * size the file system or provider reports, and, when that is missing or wrong, by stopping
 * the read one byte past the limit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DocumentIoLimitTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun fileOf(size: Int): Uri {
        val file = File(context.cacheDir, "limit-$size.txt")
        file.writeBytes(ByteArray(size) { (it % 251).toByte() })
        return Uri.fromFile(file)
    }

    @Test
    fun a_file_at_the_limit_is_read_whole() {
        val uri = fileOf(LIMIT)
        assertArrayEquals(DocumentIo.readBytes(context, uri), DocumentIo.readBytes(context, uri, LIMIT.toLong()))
    }

    @Test
    fun a_file_one_byte_over_the_limit_is_refused() {
        val e = assertThrows(DocumentTooLargeException::class.java) {
            DocumentIo.readBytes(context, fileOf(LIMIT + 1), LIMIT.toLong())
        }
        assertEquals(LIMIT.toLong(), e.limit)
    }

    @Test
    fun a_provider_that_reports_no_size_is_read_only_one_byte_past_the_limit() {
        val stream = EndlessStream()
        val uri = Uri.parse("content://dev.kern.test.nosize/big.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, stream)
        assertThrows(DocumentTooLargeException::class.java) { DocumentIo.readBytes(context, uri, LIMIT.toLong()) }
        assertTrue("read ${stream.given} bytes", stream.given <= LIMIT + MAX_CHUNK)
    }

    @Test
    fun a_provider_that_reports_no_size_still_gives_a_small_document_whole() {
        val bytes = "hello".toByteArray()
        val uri = Uri.parse("content://dev.kern.test.nosize/small.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, bytes.inputStream())
        assertArrayEquals(bytes, DocumentIo.readBytes(context, uri, LIMIT.toLong()))
    }

    @Test
    fun a_reported_size_over_the_limit_is_refused_without_reading() {
        SizeProvider.reported = LIMIT + 1L
        Robolectric.setupContentProvider(SizeProvider::class.java, SIZE_AUTHORITY)
        val stream = EndlessStream()
        val uri = Uri.parse("content://$SIZE_AUTHORITY/big.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, stream)
        assertThrows(DocumentTooLargeException::class.java) { DocumentIo.readBytes(context, uri, LIMIT.toLong()) }
        assertEquals(0L, stream.given)
    }

    @Test
    fun a_reported_size_under_the_limit_does_not_let_a_larger_document_through() {
        SizeProvider.reported = 10L
        Robolectric.setupContentProvider(SizeProvider::class.java, SIZE_AUTHORITY)
        val stream = EndlessStream()
        val uri = Uri.parse("content://$SIZE_AUTHORITY/lies.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, stream)
        assertThrows(DocumentTooLargeException::class.java) { DocumentIo.readBytes(context, uri, LIMIT.toLong()) }
        assertTrue("read ${stream.given} bytes", stream.given <= LIMIT + MAX_CHUNK)
    }

    /** A stream with no end that counts the bytes it has given. */
    private class EndlessStream : InputStream() {
        var given = 0L
        override fun read(): Int {
            given++
            return 'a'.code
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = minOf(len, MAX_CHUNK)
            b.fill('a'.code.toByte(), off, off + n)
            given += n
            return n
        }
    }

    /** Answers a size query with [reported] and nothing else. */
    class SizeProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(reported)) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

        companion object {
            var reported = 0L
        }
    }

    private companion object {
        const val LIMIT = 100_000
        const val MAX_CHUNK = 4096
        const val SIZE_AUTHORITY = "dev.kern.test.size"
    }
}

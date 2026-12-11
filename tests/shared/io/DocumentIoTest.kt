package dev.kern.shared.io

import android.app.LocaleManager
import android.content.Context
import android.net.Uri
import android.os.LocaleList
import androidx.activity.ComponentActivity
import dev.kern.i18n.AppLocale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A URI that names no file is shown under the word for a document, in the language the app
 * shows, read from the Application context an editor's view model holds.
 */
@RunWith(RobolectricTestRunner::class)
class DocumentIoTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** No provider answers for this authority and the URI has no path segment. */
    private val nameless: Uri = Uri.parse("content://dev.kern.test.none")

    /** The same with the file scheme: the path is empty, a blank name. */
    private val namelessFile: Uri = Uri.Builder().scheme("file").build()

    /** A content URI whose last segment is blank after its last slash. */
    private val trailingSlash: Uri = Uri.parse("content://dev.kern.test.none/document/primary%3ADocuments%2F")

    @Test
    @Config(sdk = [35])
    fun a_uri_with_no_name_reads_as_document_in_english() {
        assertEquals("document", DocumentIo.displayName(context, nameless))
        assertEquals("document", DocumentIo.displayName(context, namelessFile))
        assertEquals("document", DocumentIo.displayName(context, trailingSlash))
    }

    @Test
    @Config(sdk = [26])
    fun below_android_13_the_word_follows_the_language_the_app_keeps() {
        AppLocale.set(Robolectric.buildActivity(ComponentActivity::class.java).create().get(), "de")
        assertEquals("Dokument", DocumentIo.displayName(context, nameless))
        assertEquals("Dokument", DocumentIo.displayName(context, namelessFile))
    }

    @Test
    @Config(sdk = [35])
    fun from_android_13_the_word_follows_the_system_choice() {
        context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags("ja")
        assertEquals("文書", DocumentIo.displayName(context, nameless))
    }

    @Test
    @Config(sdk = [35])
    fun a_named_file_keeps_its_own_name() {
        assertEquals("notes.txt", DocumentIo.displayName(context, Uri.parse("file:///sdcard/Documents/notes.txt")))
    }
}

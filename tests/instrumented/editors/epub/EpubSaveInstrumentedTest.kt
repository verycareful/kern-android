package dev.kern.editors.epub

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import dev.kern.R
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Saving a book on Android's own runtime, typing through the real text field. */
@RunWith(AndroidJUnit4::class)
class EpubSaveInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var book: File
    private lateinit var vm: EpubEditorViewModel

    @Before
    fun prepare() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext.applicationContext as Application
        book = File(app.cacheDir, "epub-save-test.epub")
        instrumentation.runOnMainSync { vm = EpubEditorViewModel(app) }
    }

    @After
    fun deleteBook() {
        book.delete()
        app.deleteSharedPreferences("epub-save-test")
    }

    private fun save(): String {
        var ok: Boolean? = null
        compose.runOnUiThread { vm.save { success, _ -> ok = success } }
        compose.waitUntil(TIMEOUT_MS) { ok != null }
        assertEquals(true, ok)
        return ZipFile(book).use { zip -> zip.getInputStream(zip.getEntry("ch.xhtml")).readBytes().decodeToString() }
    }

    @Test
    fun typing_changes_only_what_was_typed_and_a_second_save_keeps_the_first() {
        ZipOutputStream(book.outputStream()).use { zip ->
            val entries = mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="b.opf"/></rootfiles></container>""",
                "b.opf" to """<package><metadata/><manifest><item id="c" href="ch.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>""",
                "ch.xhtml" to chapter("there", "Two"),
            )
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides KernSettings(app.getSharedPreferences("epub-save-test", 0))) {
                KernTheme { EpubEditorScreen(Uri.fromFile(book).toString(), vm) }
            }
        }
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(FIRST).fetchSemanticsNodes().isNotEmpty() }
        // A book opens for reading; the pen starts editing.
        compose.onNodeWithContentDescription(app.getString(R.string.text_mode_edit)).performClick()

        val first = compose.onNode(hasSetTextAction() and hasText(FIRST))
        first.performTextInputSelection(TextRange(FIRST.length))
        first.performTextInput(" now")
        assertEquals(chapter("there now", "Two"), save())

        val second = compose.onNode(hasSetTextAction() and hasText("Two"))
        second.performTextInputSelection(TextRange("Two".length))
        second.performTextInput(" & more")
        assertEquals(chapter("there now", "Two &amp; more"), save())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val FIRST = "Café link שלום1\nthere"

        fun chapter(end: String, second: String) = "<?xml version='1.0' encoding='utf-8'?>\n<html><head><title/></head><body>" +
            "<p>Caf&eacute; <a href=\"x\"><em>link</em></a> <span dir=\"rtl\">שלום</span><sup><a href=\"#n\">1</a></sup><br/>\n$end</p>" +
            "<p>$second</p></body></html>"
    }
}

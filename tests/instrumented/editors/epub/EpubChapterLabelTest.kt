package dev.kern.editors.epub

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.shared.theme.KernTheme
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The label above a chapter is the book's own title, shown as the book writes it. */
@RunWith(AndroidJUnit4::class)
class EpubChapterLabelTest {

    @get:Rule
    val compose = createComposeRule()

    private val book = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "chapter-label.epub")

    @After
    fun deleteBook() {
        book.delete()
    }

    @Test
    fun a_chapter_title_is_not_capitalised() {
        writeBook()
        val route = Uri.fromFile(book).toString()
        compose.setContent { KernTheme { EpubEditorScreen(route) } }

        compose.waitUntil(LOAD_TIMEOUT_MS) {
            compose.onAllNodesWithText("Body text.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Giriş bölümü").assertIsDisplayed()
    }

    private fun writeBook() {
        val entries = mapOf(
            "META-INF/container.xml" to """<?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>""",
            "content.opf" to """<?xml version="1.0"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="id">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Book</dc:title></metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine toc="ncx"><itemref idref="c1"/></spine>
                </package>""",
            "toc.ncx" to """<?xml version="1.0"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <navMap><navPoint id="n1"><navLabel><text>Giriş bölümü</text></navLabel><content src="ch1.xhtml"/></navPoint></navMap>
                </ncx>""",
            "ch1.xhtml" to """<?xml version="1.0"?>
                <html xmlns="http://www.w3.org/1999/xhtml"><head><title>c1</title></head><body><p>Body text.</p></body></html>""",
        )
        ZipOutputStream(book.outputStream()).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.trimIndent().toByteArray())
                zip.closeEntry()
            }
        }
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}

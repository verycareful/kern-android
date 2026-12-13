package dev.kern.editors.epub

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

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

    @Test
    fun a_title_is_drawn_the_same_in_a_left_to_right_and_a_right_to_left_app() {
        writeBook(ENGLISH_TITLE)
        val route = Uri.fromFile(book).toString()
        var direction by mutableStateOf(LayoutDirection.Ltr)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) { KernTheme { EpubEditorScreen(route) } }
        }
        compose.waitUntil(LOAD_TIMEOUT_MS) {
            compose.onAllNodesWithText("Body text.").fetchSemanticsNodes().isNotEmpty()
        }
        fun drawnIn(layout: LayoutDirection): List<Bitmap> {
            direction = layout
            compose.waitForIdle()
            val nodes = compose.onAllNodesWithText(ENGLISH_TITLE, useUnmergedTree = true)
            return List(nodes.fetchSemanticsNodes().size) { nodes[it].captureToImage().asAndroidBitmap() }
        }
        fun assertSameInBoth(titles: Int) {
            val leftToRight = drawnIn(LayoutDirection.Ltr)
            val rightToLeft = drawnIn(LayoutDirection.Rtl)
            assertEquals(titles, leftToRight.size)
            leftToRight.forEachIndexed { i, drawn -> assertTrue("title $i differs", drawn.looksLike(rightToLeft[i])) }
        }

        // The label above the chapter, then the label and the title in the list of contents.
        assertSameInBoth(titles = 1)
        direction = LayoutDirection.Ltr
        val contents = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.epub_toc)
        compose.onNodeWithContentDescription(contents).performClick()
        compose.waitForIdle()
        assertSameInBoth(titles = 2)
    }

    /** The same size, and no pixel further apart than anti-aliasing rounds. */
    private fun Bitmap.looksLike(other: Bitmap): Boolean {
        if (width != other.width || height != other.height) return false
        return (0 until width).all { x ->
            (0 until height).all { y ->
                val mine = getPixel(x, y)
                val theirs = other.getPixel(x, y)
                listOf(0, 8, 16).all { shift -> abs((mine shr shift and 0xFF) - (theirs shr shift and 0xFF)) <= ROUNDING }
            }
        }
    }

    private fun writeBook(title: String = "Giriş bölümü") {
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
                  <navMap><navPoint id="n1"><navLabel><text>$title</text></navLabel><content src="ch1.xhtml"/></navPoint></navMap>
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
        const val ROUNDING = 8
        const val ENGLISH_TITLE = "What is Kern?"
    }
}

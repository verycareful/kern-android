package dev.kern.editors.pdf

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.pdfbridge.PdfLeftOut
import dev.kern.shared.io.FileDocumentTarget
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Text whose font the file does not embed is drawn with one of the device's fonts, whether it asks for a
 * sans, a serif or a monospaced face.
 */
@RunWith(AndroidJUnit4::class)
class PdfNonEmbeddedFontInstrumentedTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        dir = File(cache, "non-embedded-font-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    @Test
    fun sans_text_is_drawn() = assertTextDrawn("Helvetica")

    @Test
    fun serif_text_is_drawn() = assertTextDrawn("Times-Roman")

    @Test
    fun monospaced_text_is_drawn() = assertTextDrawn("Courier")

    private fun assertTextDrawn(baseFont: String) {
        val pdf = TestPdfs.withEditableText(File(dir, "$baseFont.pdf"), 1, baseFont)
        // The session gets a folder of its own: a session deletes every entry beside it that no open session holds.
        PdfEditSession.create(File(dir, "sessions/session"), FileDocumentTarget(pdf)) { "D:20261208120000+05'30'" }
            .use { session ->
                // One pixel per point. `page 1` starts 20 points from the left, its baseline 40 from the top.
                val render = session.render(0, TestPdfs.WIDTH)
                val page = render.bitmap
                val inked = (20 until 120).sumOf { x -> (16 until 48).count { y -> Color.red(page.getPixel(x, y)) < 128 } }
                assertTrue("$baseFont drew $inked dark pixels", inked > MIN_INKED_PIXELS)
                assertEquals("$baseFont left text out", emptyList<PdfLeftOut>(), render.leftOut)
            }
    }

    private companion object {
        /** Far below what six 24 point glyphs cover, and above the nothing of a page whose text is left out. */
        const val MIN_INKED_PIXELS = 100
    }
}

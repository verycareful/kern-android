package dev.kern.editors.pdf

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.uiText
import dev.kern.pdfbridge.PdfLeftOut
import dev.kern.pdfbridge.PdfLeftOutKind
import dev.kern.shared.io.FileDocumentTarget
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The text a page picture leaves out reaches the notice above the pages. */
@RunWith(AndroidJUnit4::class)
class PdfLeftOutInstrumentedTest {

    private lateinit var app: Application
    private lateinit var dir: File

    @Before
    fun makeDir() {
        app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        dir = File(app.cacheDir, "left-out-test").apply { deleteRecursively(); mkdirs() }
        File(app.cacheDir, "pdf-session").deleteRecursively()
    }

    @After
    fun dropDir() {
        dir.deleteRecursively()
    }

    private fun open(pdf: File): PdfEditorViewModel {
        lateinit var opened: PdfEditorViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            opened = PdfEditorViewModel(app)
            opened.start("file://${pdf.absolutePath}")
        }
        await("the PDF to open") { !opened.loading }
        assertNull(opened.error)
        await("the text") { opened.unavailableReason == null }
        return opened
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(25)
        }
    }

    @Test
    fun a_page_that_draws_all_its_text_gives_no_notice() {
        val vm = open(TestPdfs.withEditableText(File(dir, "plain.pdf"), 1))
        runBlocking { vm.renderPage(0, TestPdfs.WIDTH) }
        assertNull(vm.leftOutNotice)
    }

    @Test
    fun a_render_names_the_font_whose_letters_the_device_lacks() {
        val pdf = TestPdfs.withEditableText(File(dir, "dingbats.pdf"), 1, SYMBOL_FONT)
        PdfEditSession.create(File(dir, "sessions/session"), FileDocumentTarget(pdf)) { "D:20261209120000+05'30'" }
            .use { session ->
                assertEquals(listOf(PdfLeftOut(PdfLeftOutKind.GlyphMissing, SYMBOL_FONT)), session.render(0, TestPdfs.WIDTH).leftOut)
            }
    }

    @Test
    fun a_font_left_out_on_two_pages_is_named_once_in_the_notice() {
        val vm = open(TestPdfs.withEditableText(File(dir, "dingbats.pdf"), 2, SYMBOL_FONT))
        assertNull(vm.leftOutNotice)
        runBlocking {
            vm.renderPage(0, TestPdfs.WIDTH)
            vm.renderPage(1, TestPdfs.WIDTH)
        }
        assertEquals(
            UiText.Lines(listOf(uiText(R.string.pdf_left_out_title), uiText(R.string.pdf_left_out_glyph_missing, SYMBOL_FONT))),
            vm.leftOutNotice,
        )
    }

    private companion object {
        /** A symbol font the PDF does not embed; no face of the device has all of its letters. */
        const val SYMBOL_FONT = "ZapfDingbats"
    }
}

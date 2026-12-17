package dev.kern.editors.pdf

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A page drawn once is kept for when it scrolls back, and each page has its own shape before it is drawn. */
@RunWith(AndroidJUnit4::class)
class PdfPageCacheInstrumentedTest {

    private val widths = listOf(300, 600, 300, 300)

    private lateinit var dir: File
    private lateinit var vm: PdfEditorViewModel

    @Before
    fun open() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        dir = File(app.cacheDir, "page-cache-test").apply { deleteRecursively(); mkdirs() }
        File(app.cacheDir, "pdf-session").deleteRecursively()
        val pdf = TestPdfs.makeSized(File(dir, "mixed.pdf"), widths)
        onMain {
            vm = PdfEditorViewModel(app)
            vm.start("file://${pdf.absolutePath}")
        }
        // Drawing waits for the engine, which no composition is here to announce.
        await("the PDF to open") { !vm.loading && vm.canSelectText }
    }

    @After
    fun close() {
        dir.deleteRecursively()
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(25)
        }
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    @Test
    fun every_page_gets_its_own_shape() {
        await("the wide page's shape") { vm.pageShape(1) != vm.pageShape(0) }
        assertEquals(TestPdfs.HEIGHT / 300f, vm.pageShape(0), SHAPE_TOLERANCE)
        assertEquals(TestPdfs.HEIGHT / 600f, vm.pageShape(1), SHAPE_TOLERANCE)
    }

    @Test
    fun a_page_drawn_once_is_not_drawn_again() {
        val first = runBlocking { vm.renderPage(0, WIDTH_PX) }
        assertNotNull(first)
        assertSame(first, runBlocking { vm.renderPage(0, WIDTH_PX) })
        assertSame(first, vm.cachedPage(0, WIDTH_PX))
        assertNull(vm.cachedPage(0, WIDTH_PX * 2))
    }

    @Test
    fun pages_past_the_screen_are_drawn_ahead() {
        runBlocking { vm.prefetch(listOf(2, 3, widths.size, -1), WIDTH_PX) }
        assertNotNull(vm.cachedPage(2, WIDTH_PX))
        assertNotNull(vm.cachedPage(3, WIDTH_PX))
        assertNull(vm.cachedPage(0, WIDTH_PX))
    }

    @Test
    fun an_edit_draws_the_page_it_changed_again() {
        val before = runBlocking { vm.renderPage(0, WIDTH_PX) }
        val untouched = runBlocking { vm.renderPage(2, WIDTH_PX) }
        onMain { vm.requestEdit(PageOrder.rotate(setOf(0), PageOrder.ROTATE_RIGHT)) }
        onMain { vm.editWithoutCopy() }
        await("the edit") { vm.dirty && !vm.editBusy }
        assertNull(vm.cachedPage(0, WIDTH_PX))
        assertSame(untouched, vm.cachedPage(2, WIDTH_PX))
        assertNotSame(before, runBlocking { vm.renderPage(0, WIDTH_PX) })
    }

    @Test
    fun a_save_right_after_an_edit_does_not_leave_the_old_shapes() {
        val last = LONG_PAGES - 1
        val pdf = TestPdfs.makeSized(File(dir, "long.pdf"), List(LONG_PAGES) { 300 })
        onMain {
            vm = PdfEditorViewModel(InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application)
            vm.start("file://${pdf.absolutePath}")
        }
        await("the long PDF to open") { !vm.loading && vm.canSelectText }
        onMain { vm.requestEdit(PageOrder.rotate(setOf(last), PageOrder.ROTATE_RIGHT)) }
        onMain { vm.editWithoutCopy() }
        await("the edit") { vm.dirty && !vm.editBusy }
        var saved: Boolean? = null
        onMain { vm.save { ok, _ -> saved = ok } }
        await("the save") { saved != null }
        assertEquals(true, saved)
        // The save closed the document its pages were being read from.
        await("the turned page to get its new shape") { vm.pageShape(last) < 1f }
        assertEquals(300f / TestPdfs.HEIGHT, vm.pageShape(last), SHAPE_TOLERANCE)
    }

    private companion object {
        const val WIDTH_PX = 200
        /** Enough pages that their shapes are still being read when a save follows an edit. */
        const val LONG_PAGES = 3000
        const val SHAPE_TOLERANCE = 0.01f
    }
}

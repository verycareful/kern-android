// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.place

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelStore
import dev.kern.editors.csv.CsvEditorScreen
import dev.kern.editors.csv.CsvEditorViewModel
import dev.kern.editors.epub.EpubEditorScreen
import dev.kern.editors.epub.EpubEditorViewModel
import dev.kern.editors.excel.ExcelEditorScreen
import dev.kern.editors.excel.ExcelEditorViewModel
import dev.kern.editors.pptx.FakeSlidesDeck
import dev.kern.editors.pptx.SlidesEditorViewModel
import dev.kern.editors.text.TextEditorScreen
import dev.kern.editors.text.TextEditorViewModel
import dev.kern.editors.word.WordEditorScreen
import dev.kern.editors.word.WordEditorViewModel
import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.shared.DocumentFormat
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Leaving a file and opening it again, through each editor's own screen. A screen notes where it
 * is once it is laid out, so a place that still stands then is a place the screen went to; the
 * places past the end of a file show that the screen did note its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditorPlaceTest {

    private lateinit var dir: File
    private val app get() = RuntimeEnvironment.getApplication()
    private val stores = mutableListOf<ViewModelStore>()
    private var screen by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var composed = false

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun makeDir() {
        dir = File("build/tmp/editor-place-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        leave()
        dir.deleteRecursively()
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Lets the screen lay itself out and note where it is. */
    private fun settle() = repeat(5) {
        compose.waitForIdle()
        idle(20)
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            if (composed) compose.waitForIdle()
            idle(20)
            Thread.sleep(5)
        }
    }

    private fun uri(file: File): Uri = Uri.fromFile(file.absoluteFile)

    private fun <T : AndroidViewModel> kept(vm: T): T =
        vm.also { stores += ViewModelStore().apply { put("vm", it) } }

    /** Leaves the editor, as going back does: the screen goes, then its view model. */
    private fun leave() {
        screen = null
        if (composed) compose.waitForIdle()
        stores.forEach { it.clear() }
        stores.clear()
    }

    private fun show(loading: () -> Boolean, screen: @Composable () -> Unit) {
        this.screen = screen
        if (!composed) {
            composed = true
            val settings = KernSettings.create(app)
            compose.setContent {
                CompositionLocalProvider(LocalKernSettings provides settings) { KernTheme { this.screen?.invoke() } }
            }
        }
        waitFor { !loading() }
        settle()
    }

    private fun place(file: File, vararg values: Pair<String, Int>) = PlaceStore.of(app).put(uri(file), mapOf(*values))

    private fun csv(rows: Int) = File(dir, "data.csv").apply {
        writeText((1..rows).joinToString("\n") { r -> (1..40).joinToString(",") { c -> "$r.$c" } })
    }

    private fun showCsv(file: File) = kept(CsvEditorViewModel(app)).also { vm ->
        show({ vm.loading }) { CsvEditorScreen(uri(file).toString(), vm) }
    }

    @Test
    fun csv_opensAtTheCellItWasLeftAt_andIsUnchanged() {
        val file = csv(rows = 300)
        place(file, PlaceKeeper.ROW to 120, PlaceKeeper.COLUMN to 7)
        val vm = showCsv(file)
        assertEquals(120 to 7, vm.places[PlaceKeeper.ROW] to vm.places[PlaceKeeper.COLUMN])
        assertFalse(vm.dirty)
    }

    @Test
    fun csv_shorterThanItWas_opensAtItsEnd_andKeepsThatPlace() {
        val file = csv(rows = 300)
        place(file, PlaceKeeper.ROW to 5_000)
        val row = showCsv(file).places[PlaceKeeper.ROW]
        assertTrue("$row", row in 200..299)
        leave()
        assertEquals(row, PlaceStore.of(app).get(uri(file))[PlaceKeeper.ROW])
    }

    @Test
    fun excel_opensTheSheetItWasLeftOn_andAnotherSheetAtItsStart() {
        val file = File(dir, "book.xlsx")
        XSSFWorkbook().use { wb ->
            for (name in listOf("One", "Two")) wb.createSheet(name).let { s -> repeat(200) { r -> s.createRow(r).createCell(0).setCellValue("$name $r") } }
            file.outputStream().use(wb::write)
        }
        place(file, PlaceKeeper.SHEET to 1, PlaceKeeper.ROW to 90)
        val vm = kept(ExcelEditorViewModel(app))
        show({ vm.loading }) { ExcelEditorScreen(uri(file).toString(), vm) }
        assertEquals(1, vm.currentSheet)
        assertEquals("Two 0", vm.rows[0][0])
        assertEquals(90, vm.places[PlaceKeeper.ROW])
        vm.selectSheet(0)
        settle()
        assertEquals(0 to 0, vm.places[PlaceKeeper.SHEET] to vm.places[PlaceKeeper.ROW])
    }

    private fun showWord(file: File) = kept(WordEditorViewModel(app)).also { vm ->
        show({ vm.loading }) { WordEditorScreen(uri(file).toString(), vm) }
    }

    @Test
    fun word_opensAtTheBlockItWasLeftAt_orAtItsEndWhenShorter() {
        val file = File(dir, "letter.docx")
        XWPFDocument().use { doc ->
            repeat(200) { i -> doc.createParagraph().createRun().setText("Paragraph $i ".repeat(30)) }
            file.outputStream().use(doc::write)
        }
        place(file, PlaceKeeper.ITEM to 80, PlaceKeeper.PART to 500_000)
        val vm = showWord(file)
        assertEquals(80, vm.places[PlaceKeeper.ITEM])
        assertEquals(500_000f, vm.places[PlaceKeeper.PART].toFloat(), 20_000f)
        assertFalse(vm.dirty)
        leave()
        place(file, PlaceKeeper.ITEM to 5_000)
        val item = showWord(file).places[PlaceKeeper.ITEM]
        assertTrue("$item", item in 150..201)
    }

    private fun book(): File = File(dir, "book.epub").apply {
        val body = (0 until 100).joinToString("") { "<p>${"Block $it ".repeat(40)}</p>" }
        val entries = listOf(
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "content.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata/><manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/><item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>""",
            "c1.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>""",
            "c2.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>""",
        )
        ZipOutputStream(outputStream()).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    @Test
    fun epub_opensAtTheBlockItWasLeftAt_andAnotherChapterAtItsBeginning() {
        val file = book()
        place(file, PlaceKeeper.CHAPTER to 1, PlaceKeeper.ITEM to 40, PlaceKeeper.PART to 250_000)
        val vm = kept(EpubEditorViewModel(app))
        show({ vm.loading }) { EpubEditorScreen(uri(file).toString(), vm) }
        assertEquals(1, vm.currentChapter)
        assertEquals(40, vm.places[PlaceKeeper.ITEM])
        assertEquals(250_000f, vm.places[PlaceKeeper.PART].toFloat(), 20_000f)
        vm.goToChapter(vm.currentChapter - 1)
        settle()
        assertEquals(listOf(0, 0, 0), listOf(PlaceKeeper.CHAPTER, PlaceKeeper.ITEM, PlaceKeeper.PART).map { vm.places[it] })
    }

    @Test
    fun powerPoint_opensAtTheSlideItWasLeftAt_orAtTheLastWhenShorter() {
        val file = File(dir, "deck.pptx").apply { writeText("deck") }
        fun open() = kept(
            SlidesEditorViewModel(app, { FakeSlidesDeck(it, List(5) { n -> "Slide $n" }) }, Dispatchers.Unconfined, Dispatchers.Unconfined),
        ).also { vm ->
            vm.start(uri(file).toString())
            waitFor { !vm.loading }
        }
        open().goToSlide(3)
        idle(20)
        leave()
        assertEquals(3, open().currentSlide)
        leave()
        place(file, PlaceKeeper.SLIDE to 40)
        assertEquals(4, open().currentSlide)
    }

    private fun showText(file: File, format: DocumentFormat) = kept(TextEditorViewModel(app)).also { vm ->
        vm.language = { _, _ -> null }
        vm.render = { _, _ -> KernkraftMarkdown.Result.EngineMissing }
        show({ vm.loading }) { TextEditorScreen(uri(file).toString(), format, vm) }
    }

    @Test
    fun text_opensAtTheLineAndCaretItWasLeftAt_orAtItsEndWhenShorter() {
        // Over 99 lines, so numbering them widens the gutter and wraps the long lines again.
        val text = (0 until 1_500).joinToString("\n") { "line $it ".repeat(12).trim() }
        val file = File(dir, "notes.txt").apply { writeText(text) }
        val top = text.indexOf("line 700 ")
        place(file, PlaceKeeper.TOP to top, PlaceKeeper.CARET to 12)
        val vm = showText(file, DocumentFormat.TEXT)
        assertEquals(top to 12, vm.places[PlaceKeeper.TOP] to vm.places[PlaceKeeper.CARET])
        assertEquals(12, vm.state.selection.end)
        assertFalse(vm.dirty)
        assertFalse(vm.canUndo)
        leave()
        place(file, PlaceKeeper.TOP to 10_000_000, PlaceKeeper.CARET to 10_000_000)
        val end = showText(file, DocumentFormat.TEXT).places
        assertTrue("${end[PlaceKeeper.TOP]}", end[PlaceKeeper.TOP] in text.indexOf("line 1400 ") until text.length)
        assertEquals(text.length, end[PlaceKeeper.CARET])
    }

    @Test
    fun text_aProblemsLine_isShown_ratherThanThePlace() {
        val text = (0 until 1_500).joinToString("\n") { "line $it" }
        val file = File(dir, "notes.md").apply { writeText(text) }
        place(file, PlaceKeeper.TOP to text.indexOf("line 1200\n"))
        val vm = showText(file, DocumentFormat.MARKDOWN)
        vm.goToLine(401)
        settle()
        val top = vm.places[PlaceKeeper.TOP]
        assertTrue("$top", top in text.indexOf("line 300\n")..text.indexOf("line 400\n"))
    }

    @Test
    fun markdown_opensInTheModeItWasLeftIn() {
        val file = File(dir, "notes.md").apply { writeText("# One\n") }
        val first = showText(file, DocumentFormat.MARKDOWN)
        assertEquals(TextEditorViewModel.Mode.PREVIEW, first.mode)
        first.showEditor()
        leave()
        val second = showText(file, DocumentFormat.MARKDOWN)
        assertEquals(TextEditorViewModel.Mode.EDIT, second.mode)
        second.showPreview()
        leave()
        assertEquals(TextEditorViewModel.Mode.PREVIEW, showText(file, DocumentFormat.MARKDOWN).mode)
    }

    @Test
    fun aMove_isKeptOnceTheReaderIsStill_withoutLeaving() {
        val file = csv(rows = 300)
        val vm = showCsv(file)
        vm.places.note(PlaceKeeper.ROW to 33)
        idle(PlaceKeeper.SETTLE_MS / 2)
        assertTrue(PlaceStore.of(app).get(uri(file))[PlaceKeeper.ROW] != 33)
        idle(PlaceKeeper.SETTLE_MS)
        assertEquals(33, PlaceStore.of(app).get(uri(file))[PlaceKeeper.ROW])
    }

    @Test
    fun aFileThatFailsToOpen_getsNoPlace() {
        val file = File(dir, "gone.csv")
        val vm = kept(CsvEditorViewModel(app))
        vm.start(uri(file).toString())
        waitFor { !vm.loading }
        leave()
        assertEquals(emptyMap<String, Int>(), PlaceStore.of(app).get(uri(file)))
    }
}

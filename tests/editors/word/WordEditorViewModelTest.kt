package dev.kern.editors.word

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import java.util.zip.ZipInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import dev.kern.R
import dev.kern.i18n.uiQuantity
import dev.kern.i18n.uiText
import dev.kern.shared.find.settle

/** Find and replace through the Word ViewModel: paragraphs keep their formatting, tables are searched too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WordEditorViewModelTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        dir = File("build/tmp/word-editor-vm-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    /** Paragraph 0: "The " + bold "cat" + " sat". Block 1: a 1x2 table "cat", "dog". Paragraph 2: "cat cat". */
    private fun open(): WordEditorViewModel {
        val out = ByteArrayOutputStream()
        XWPFDocument().use { doc ->
            doc.createParagraph().also { p ->
                p.createRun().setText("The ")
                p.createRun().also { it.setText("cat"); it.isBold = true }
                p.createRun().setText(" sat")
            }
            doc.createTable(1, 2).getRow(0).also { it.getCell(0).setText("cat"); it.getCell(1).setText("dog") }
            doc.createParagraph().createRun().setText("cat cat")
            doc.write(out)
        }
        return openBytes(out.toByteArray())
    }

    /** A one-row table whose first cell is locked against editing and removal. */
    private fun openProtected(): WordEditorViewModel = openBytes(
        docx(
            "<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/><w:gridCol/></w:tblGrid><w:tr>" +
                "<w:sdt><w:sdtPr><w:lock w:val=\"sdtContentLocked\"/></w:sdtPr><w:sdtContent>${cell(para("cat"))}</w:sdtContent></w:sdt>" +
                "${cell(para("cat"))}</w:tr></w:tbl>",
        ),
    )

    private fun openBytes(bytes: ByteArray): WordEditorViewModel {
        val file = File(dir, "doc.docx").apply { writeBytes(bytes) }
        val vm = WordEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(file.absoluteFile).toString())
        waitFor { !vm.loading }
        vm.find.open()
        vm.find.query = "cat"
        vm.find.replacement = "tiger"
        vm.search.settle()
        return vm
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    private fun isBold(vm: WordEditorViewModel, block: Int, start: Int, end: Int): Boolean =
        vm.fields.getValue(block).annotatedString.spanStyles.any {
            it.item.fontWeight == FontWeight.Bold && it.start <= start && it.end >= end
        }

    @Test
    fun find_coversParagraphsAndTableCellsInOrder() {
        val vm = open()
        assertEquals(4, vm.matchCount)
        assertEquals(listOf(0, 1, 2, 2), vm.matches.map { it.key.block })
        assertTrue(vm.matches[1].key.isCell)
    }

    @Test
    fun replaceCurrent_keepsTheReplacedWordsFormatting() {
        val vm = open()
        vm.replaceCurrent()
        assertEquals("The tiger sat", vm.fields.getValue(0).text)
        assertTrue(isBold(vm, 0, 4, 9))
        assertFalse(isBold(vm, 0, 0, 4))
        assertTrue(vm.dirty)
        vm.search.settle()
        assertEquals(3, vm.matchCount)
    }

    @Test
    fun replaceAll_keepsFormattingReachesTablesAndUndoesInOneStep() {
        val vm = open()
        vm.replaceAll()
        assertEquals("The tiger sat", vm.fields.getValue(0).text)
        assertTrue(isBold(vm, 0, 4, 9))
        assertEquals(listOf(listOf("tiger", "dog")), vm.tableStates.getValue(1).rows)
        assertEquals("tiger tiger", vm.fields.getValue(2).text)
        assertEquals(uiQuantity(R.plurals.find_replaced, 4), vm.find.message!!.text)
        vm.undo()
        assertEquals("The cat sat", vm.fields.getValue(0).text)
        assertEquals(listOf(listOf("cat", "dog")), vm.tableStates.getValue(1).rows)
        assertEquals("cat cat", vm.fields.getValue(2).text)
    }

    @Test
    fun replaceCurrent_inATableCell() {
        val vm = open()
        vm.find.next(vm.matchCount)
        vm.replaceCurrent()
        assertEquals(listOf(listOf("tiger", "dog")), vm.tableStates.getValue(1).rows)
    }

    @Test
    fun matchCase_isOnByDefault() {
        val vm = open()
        vm.find.query = "Cat"
        vm.search.settle()
        assertEquals(0, vm.matchCount)
        vm.find.matchCase = false
        vm.search.settle()
        assertEquals(4, vm.matchCount)
    }

    /** Block 0 as [open] makes it, saved to a new file and read back. */
    private fun saved(vm: WordEditorViewModel): ByteArray {
        val target = File(dir, "saved.docx").absoluteFile
        var ok: Boolean? = null
        vm.exportTo(Uri.fromFile(target)) { done, _ -> ok = done }
        waitFor { ok != null }
        assertEquals(true, ok)
        return target.readBytes()
    }

    private fun documentXml(bytes: ByteArray): String =
        ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == "word/document.xml" }
            String(zip.readBytes())
        }

    @Test
    fun typing_keepsTheParagraphsFormatting() {
        val vm = open()
        // The text field hands back plain text after every keystroke.
        vm.onValueChange(0, TextFieldValue("The cats sat"))
        assertTrue(isBold(vm, 0, 4, 8))
        assertFalse(isBold(vm, 0, 0, 4))
        val runs = (WordDocument.read(saved(vm)).blocks[0] as WordDocument.ParagraphBlock).runs
        assertEquals(listOf("The " to false, "cats" to true, " sat" to false), runs.map { it.text to it.style.bold })
    }

    @Test
    fun undoneChanges_leaveTheFileAsItWas() {
        val vm = open()
        val original = documentXml(saved(vm))
        val opened = vm.paraProps.getValue(0).align
        vm.setFocus(0)
        vm.setAlignment(WordDocument.Align.CENTER)
        vm.increaseIndent()
        vm.toggleItalic()
        vm.openTableEditor(1)
        vm.insertTableRow(1)
        vm.saveTableEditor()
        repeat(4) { vm.undo() }
        assertEquals(original, documentXml(saved(vm)))
    }

    @Test
    fun tableEditor_savesInsertedColumnsAndDropsThemOnCancel() {
        val vm = open()
        vm.openTableEditor(1)
        vm.insertTableColumn(0)
        vm.closeTableEditor()
        vm.openTableEditor(1)
        vm.deleteTableColumn(0)
        vm.saveTableEditor()
        val table = WordDocument.read(saved(vm)).blocks[1] as WordDocument.TableBlock
        assertEquals(listOf(listOf("dog")), table.rows)
    }

    @Test
    fun aProtectedCell_takesNoTyping() {
        val vm = openProtected()
        vm.openTableEditor(0)
        assertTrue(vm.activeCellReadOnly)
        vm.updateActiveTableCell(0, 0, "dog")
        vm.updateActiveTableCell(0, 1, "dog")
        assertEquals(listOf(listOf("cat", "dog")), vm.activeTableData)
    }

    @Test
    fun replaceCurrent_leavesAProtectedCellAndSaysWhy() {
        val vm = openProtected()
        vm.replaceCurrent()
        assertEquals(listOf(listOf("cat", "cat")), vm.tableStates.getValue(0).rows)
        assertEquals(uiText(R.string.word_cell_protected), vm.find.message!!.text)
        assertFalse(vm.dirty)
    }

    @Test
    fun replaceAll_passesProtectedCellsAndSaysSo() {
        val vm = openProtected()
        vm.replaceAll()
        assertEquals(listOf(listOf("cat", "tiger")), vm.tableStates.getValue(0).rows)
        assertEquals(
            uiText(R.string.find_replaced_and_skipped, uiQuantity(R.plurals.find_replaced, 1), uiText(R.string.word_find_skipped_protected)),
            vm.find.message!!.text,
        )
    }

    @Test
    fun theTableEditor_refusesWhatTheFileProtects() {
        val vm = openProtected()
        vm.openTableEditor(0)
        assertEquals(false to true, vm.canDeleteTableColumn(0) to vm.canDeleteTableColumn(1))
        assertFalse(vm.canDeleteTableRow(0))
        assertTrue(vm.canInsertTableRow(1))
        assertTrue(vm.activeTableProtected)
        vm.deleteTableColumn(0)
        assertEquals(listOf(listOf("cat", "cat")), vm.activeTableData)
        vm.activeSelectedCol = 1
        vm.deleteTableColumn(1)
        assertEquals(listOf(listOf("cat")), vm.activeTableData)
    }

    @Test
    fun aFileThatFailsToOpen_keepsItsName() {
        val file = File(dir, "broken.docx").apply { writeBytes("not a document".toByteArray()) }
        val vm = WordEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(file.absoluteFile).toString())
        waitFor { !vm.loading }
        assertNotNull(vm.error)
        assertEquals("broken.docx", vm.fileName)
    }

    /** Types [text] at the end of paragraph [block], one character per call, [gapMs] apart. */
    private fun type(vm: WordEditorViewModel, block: Int, text: String, gapMs: Long, clock: LongArray) {
        for (ch in text) {
            clock[0] += gapMs
            val now = vm.fields.getValue(block).text + ch
            vm.onValueChange(block, TextFieldValue(now))
        }
    }

    private fun withClock(vm: WordEditorViewModel): LongArray {
        val clock = longArrayOf(0L)
        vm.clock = { clock[0] }
        return clock
    }

    @Test
    fun quickKeystrokesInOneParagraph_undoAsOneStep() {
        val vm = open()
        val clock = withClock(vm)
        type(vm, 2, " dog", gapMs = 200, clock = clock)
        assertEquals("cat cat dog", vm.fields.getValue(2).text)
        vm.undo()
        assertEquals("cat cat", vm.fields.getValue(2).text)
        assertFalse(vm.canUndo)
        vm.redo()
        assertEquals("cat cat dog", vm.fields.getValue(2).text)
    }

    @Test
    fun aPauseOrAnotherParagraph_startsANewUndoStep() {
        val vm = open()
        val clock = withClock(vm)
        type(vm, 2, " a", gapMs = 200, clock = clock)
        type(vm, 2, " b", gapMs = 2_000, clock = clock)
        type(vm, 0, "!", gapMs = 100, clock = clock)
        vm.undo()
        assertEquals("The cat sat", vm.fields.getValue(0).text)
        assertEquals("cat cat a b", vm.fields.getValue(2).text)
        vm.undo()
        assertEquals("cat cat a ", vm.fields.getValue(2).text)
        vm.undo()
        assertEquals("cat cat a", vm.fields.getValue(2).text)
        vm.undo()
        assertEquals("cat cat", vm.fields.getValue(2).text)
        assertFalse(vm.canUndo)
    }

    @Test
    fun undo_restoresOnlyTheBlocksAChangeTouched() {
        val vm = open()
        val clock = withClock(vm)
        val opened = vm.paraProps.getValue(0).align
        vm.setFocus(0)
        vm.setAlignment(WordDocument.Align.CENTER)
        type(vm, 2, "s", gapMs = 100, clock = clock)
        vm.undo()
        assertEquals("cat cat", vm.fields.getValue(2).text)
        assertEquals(WordDocument.Align.CENTER, vm.paraProps.getValue(0).align)
        vm.undo()
        assertEquals(opened, vm.paraProps.getValue(0).align)
        vm.redo()
        assertEquals(WordDocument.Align.CENTER, vm.paraProps.getValue(0).align)
        assertEquals("cat cat", vm.fields.getValue(2).text)
    }

    @Test
    fun wordAndCharacterTotals_followEditsAndUndo() {
        val vm = open()
        val clock = withClock(vm)
        // "The cat sat" + table "cat", "dog" + "cat cat"
        assertEquals(3 + 2 + 2, vm.totalWordCount)
        assertEquals(11 + 6 + 7, vm.totalCharCount)
        type(vm, 2, " dog", gapMs = 100, clock = clock)
        assertEquals(8, vm.totalWordCount)
        assertEquals(28, vm.totalCharCount)
        vm.editTableCell(1, 0, 1, "big dog")
        assertEquals(9, vm.totalWordCount)
        assertEquals(32, vm.totalCharCount)
        vm.undo()
        vm.undo()
        assertEquals(7, vm.totalWordCount)
        assertEquals(24, vm.totalCharCount)
        vm.replaceAll()
        assertEquals(7, vm.totalWordCount)
        assertEquals(24 + 4 * 2, vm.totalCharCount)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
    }
}

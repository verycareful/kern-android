package dev.kern.editors.excel

import android.net.Uri
import android.os.Looper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.apache.poi.ss.usermodel.ReadingOrder
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A sheet runs from the side the file says, and a cell reads in the order its style states. A cell
 * that states none goes by its text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExcelDirectionTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        dir = File("build/tmp/excel-direction-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    /** Row 0 reads right to left, left to right and by its text; the second sheet runs from the left. */
    private fun workbook(): ByteArray = XSSFWorkbook().use { wb ->
        val sheet = wb.createSheet("Rtl").apply { isRightToLeft = true }
        val row = sheet.createRow(0)
        listOf(ReadingOrder.RIGHT_TO_LEFT, ReadingOrder.LEFT_TO_RIGHT, null).forEachIndexed { c, order ->
            val cell = row.createCell(c)
            cell.setCellValue("c$c")
            if (order != null) cell.cellStyle = wb.createCellStyle().apply { readingOrder = order }
        }
        wb.createSheet("Ltr").createRow(0).createCell(0).setCellValue("x")
        ByteArrayOutputStream().also { wb.write(it) }.toByteArray()
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    private fun open(): ExcelEditorViewModel {
        val file = File(dir, "book.xlsx").apply { writeBytes(workbook()) }
        val vm = ExcelEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(file.absoluteFile).toString())
        waitFor { !vm.loading }
        assertNull(vm.error)
        return vm
    }

    private fun <T> saved(vm: ExcelEditorViewModel, look: (XSSFSheet) -> T): T {
        var ok: Boolean? = null
        vm.save { success, _ -> ok = success }
        waitFor { ok != null }
        assertEquals(true, ok)
        return XSSFWorkbook(ByteArrayInputStream(File(dir, "book.xlsx").readBytes())).use { look(it.getSheetAt(0)) }
    }

    private fun XSSFSheet.order(row: Int, col: Int) = (getRow(row).getCell(col).cellStyle as XSSFCellStyle).readingOrder

    @Test
    fun eachSheet_hasItsOwnDirection() {
        val vm = open()
        assertTrue(vm.rightToLeft)
        vm.selectSheet(1)
        assertFalse(vm.rightToLeft)
    }

    @Test
    fun aCell_hasTheOrderItsStyleStates() {
        val vm = open()
        assertEquals(listOf(true, false, null), (0..2).map { vm.cellRightToLeft(0, it) })
        vm.selectSheet(1)
        assertNull(vm.cellRightToLeft(0, 0))
    }

    @Test
    fun anInsertedRow_readsLikeTheRowAbove_andIsSavedSo() {
        val vm = open()
        vm.addRow()
        assertEquals(listOf(true, false, null), (0..2).map { vm.cellRightToLeft(1, it) })
        for (c in 0..2) {
            vm.select(1, c)
            vm.editSelected("n$c")
        }
        val orders = saved(vm) { sheet -> (0..2).map { sheet.order(1, it) } }
        assertEquals(listOf(ReadingOrder.RIGHT_TO_LEFT, ReadingOrder.LEFT_TO_RIGHT, ReadingOrder.CONTEXT), orders)
    }

    @Test
    fun anInsertedColumn_movesTheOrdersAfterIt_andReadsLikeTheColumnBefore() {
        val vm = open()
        vm.select(0, 0)
        vm.addColumn()
        assertEquals(listOf(true, true, false, null), (0..3).map { vm.cellRightToLeft(0, it) })
        vm.select(0, 1)
        vm.editSelected("new")
        val orders = saved(vm) { sheet -> (0..2).map { sheet.order(0, it) } }
        assertEquals(listOf(ReadingOrder.RIGHT_TO_LEFT, ReadingOrder.RIGHT_TO_LEFT, ReadingOrder.LEFT_TO_RIGHT), orders)
    }

    @Test
    fun aSave_keepsTheSheetsDirectionAndTheCellsOrder() {
        val vm = open()
        vm.select(0, 0)
        vm.editSelected("changed")
        saved(vm) { sheet ->
            assertTrue(sheet.isRightToLeft)
            assertEquals(ReadingOrder.RIGHT_TO_LEFT, sheet.order(0, 0))
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
    }
}

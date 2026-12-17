package dev.kern.editors.excel

import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.xssf.usermodel.XSSFCell
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STCellType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ExcelDocumentTest {

    /** Builds a 2-sheet workbook: Alpha (a header + a data row) and Beta (one cell). */
    private fun sampleWorkbook(): ByteArray {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val alpha = wb.createSheet("Alpha")
            alpha.createRow(0).also { it.createCell(0).setCellValue("Name"); it.createCell(1).setCellValue("Age") }
            alpha.createRow(1).also { it.createCell(0).setCellValue("Ada"); it.createCell(1).setCellValue(36.0) }
            wb.createSheet("Beta").createRow(0).createCell(0).setCellValue("X")
            wb.write(out)
        }
        return out.toByteArray()
    }

    @Test
    fun read_returnsEverySheetAndCellValue() {
        val parsed = ExcelDocument.read(sampleWorkbook())
        assertEquals(listOf("Alpha", "Beta"), parsed.sheetNames)
        assertEquals("Name", parsed.sheets[0][0][0])
        assertEquals("Ada", parsed.sheets[0][1][0])
        assertEquals("36", parsed.sheets[0][1][1]) // DataFormatter renders 36.0 as "36"
        assertEquals("X", parsed.sheets[1][0][0])
    }

    @Test
    fun read_keepsRowsAndCellsThatOnlyCarryFormatting_soTheyCanBeFilledIn() {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val sheet = wb.createSheet("Sparse")
            sheet.createRow(0).createCell(0).setCellValue("top")
            sheet.createRow(3).createCell(2).setCellValue("far")
            val bold = wb.createCellStyle().apply { setFont(wb.createFont().apply { bold = true }) }
            sheet.createRow(1).createCell(9).cellStyle = bold
            sheet.createRow(1_048_575).also { it.heightInPoints = 30f; it.createCell(0).cellStyle = bold }
            wb.write(out)
        }
        val grid = ExcelDocument.read(out.toByteArray()).sheets[0]
        assertEquals(1_048_576, grid.size)
        assertEquals(10, grid.columnCount)
        assertEquals(listOf("top") + List(9) { "" }, grid[0])
        assertEquals(List(10) { "" }, grid[1])
        assertEquals(List(10) { "" }, grid[1_048_575])
        assertEquals("far", grid[3][2])
    }

    @Test
    fun read_aValueFarDown_reachesItWithoutFillingTheRowsBetween() {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val sheet = wb.createSheet("Tall")
            sheet.createRow(0).createCell(0).setCellValue("first")
            sheet.createRow(1_048_575).createCell(0).setCellValue("last")
            wb.write(out)
        }
        val grid = ExcelDocument.read(out.toByteArray()).sheets[0]
        assertEquals(1_048_576, grid.size)
        assertEquals("last", grid[1_048_575][0])
        assertEquals("", grid[500_000][0])
    }

    @Test
    fun read_aMergePastTheLastValue_staysInTheGrid() {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val sheet = wb.createSheet("Merged")
            sheet.createRow(0).createCell(0).setCellValue("v")
            sheet.addMergedRegion(CellRangeAddress(4, 6, 1, 3))
            wb.write(out)
        }
        val grid = ExcelDocument.read(out.toByteArray()).sheets[0]
        assertEquals(7, grid.size)
        assertEquals(4, grid.columnCount)
    }

    @Test
    fun read_listsFormulaCellsPerSheet() {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val sheet = wb.createSheet("Sums")
            sheet.createRow(0).also { it.createCell(0).setCellValue(2.0); it.createCell(1).cellFormula = "A1*2" }
            wb.createSheet("Plain").createRow(0).createCell(0).setCellValue("x")
            wb.write(out)
        }
        val parsed = ExcelDocument.read(out.toByteArray())
        assertEquals(listOf(setOf(0 to 1), emptySet<Pair<Int, Int>>()), parsed.formulaCells)
    }

    @Test
    fun read_listsEveryCellAnArrayFormulaFills() {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val sheet = wb.createSheet("Array")
            for (r in 0..2) sheet.createRow(r).createCell(0).setCellValue(r + 1.0)
            sheet.setArrayFormula("A1:A3*3", CellRangeAddress.valueOf("B1:B3"))
            wb.write(out)
        }
        assertEquals(listOf(setOf(0 to 1, 1 to 1, 2 to 1)), ExcelDocument.read(out.toByteArray()).formulaCells)
    }

    @Test
    fun applyEdits_changesTargetCellAndPreservesOthers() {
        val edited = ExcelDocument.applyEditsAndSerialize(
            sampleWorkbook(),
            mapOf(Triple(0, 1, 1) to "40"),
        )
        val parsed = ExcelDocument.read(edited)
        assertEquals("40", parsed.sheets[0][1][1]) // edited (and still numeric)
        assertEquals("Ada", parsed.sheets[0][1][0]) // untouched neighbour
        assertEquals("X", parsed.sheets[1][0][0])   // untouched second sheet
    }
    @Test
    fun applyEdits_preservesColumnWidthsAndRowHeights() {
        val edited = ExcelDocument.applyEditsAndSerialize(
            sampleWorkbook(),
            edits = emptyMap(),
            colWidths = mapOf(Pair(0, 1) to 150f),
            rowHeights = mapOf(Pair(0, 1) to 50f)
        )
        val parsed = ExcelDocument.read(edited)
        
        val newColWidth = parsed.colWidths[0][1] ?: 0f
        val newRowHeight = parsed.rowHeights[0][1] ?: 0f
        
        assertEquals(150f, newColWidth, 1.0f)
        assertEquals(50f, newRowHeight, 1.0f)
    }

    /** A1 and B1 hold their text inside the cell (an inline string), not in the shared string table. A1 is bold. */
    private fun inlineStringWorkbook(): ByteArray {
        val out = ByteArrayOutputStream()
        XSSFWorkbook().use { wb ->
            val row = wb.createSheet("Inline").createRow(0)
            listOf("alpha", "beta").forEachIndexed { index, text ->
                row.createCell(index).ctCell.apply {
                    t = STCellType.INLINE_STR
                    addNewIs().t = text
                }
            }
            row.getCell(0).cellStyle = wb.createCellStyle().apply { setFont(wb.createFont().apply { bold = true }) }
            wb.write(out)
        }
        return out.toByteArray()
    }

    private fun <T> firstCell(bytes: ByteArray, look: (XSSFCell) -> T): T =
        XSSFWorkbook(ByteArrayInputStream(bytes)).use { look(it.getSheetAt(0).getRow(0).getCell(0)) }

    private fun editFirstInlineCell(value: String): ByteArray =
        ExcelDocument.applyEditsAndSerialize(inlineStringWorkbook(), mapOf(Triple(0, 0, 0) to value))

    @Test
    fun applyEdits_replacesTheTextOfAnInlineStringCell() {
        val edited = editFirstInlineCell("gamma")
        assertEquals(listOf("gamma", "beta"), ExcelDocument.read(edited).sheets[0][0])
        assertFalse(firstCell(edited) { it.ctCell.isSetIs })
    }

    @Test
    fun applyEdits_clearsAnInlineStringCell() {
        val edited = editFirstInlineCell("")
        assertEquals(listOf("", "beta"), ExcelDocument.read(edited).sheets[0][0])
    }

    @Test
    fun applyEdits_leavesNoTextBesideANumberInAnInlineStringCell() {
        val edited = editFirstInlineCell("42")
        assertEquals("42", ExcelDocument.read(edited).sheets[0][0][0])
        assertEquals(CellType.NUMERIC, firstCell(edited) { it.cellType })
        assertFalse(firstCell(edited) { it.ctCell.isSetIs })
    }

    @Test
    fun applyEdits_keepsTheStyleOfAnInlineStringCell() {
        val edited = editFirstInlineCell("gamma")
        assertEquals(true, firstCell(edited) { it.cellStyle.font.bold })
    }

    @Test
    fun applyEdits_keepsAsTextWhatOnlyProgrammingLanguagesReadAsANumber() {
        for (typed in listOf("3D", "5f", "NaN", "Infinity", "-Infinity", "1e400", "0x1p3")) {
            val edited = ExcelDocument.applyEditsAndSerialize(sampleWorkbook(), mapOf(Triple(0, 1, 0) to typed))
            assertEquals(typed, ExcelDocument.read(edited).sheets[0][1][0])
        }
    }

    @Test
    fun applyEdits_savesDecimalAndScientificTextAsANumber() {
        for ((typed, number) in listOf("40" to 40.0, "-1.5" to -1.5, "+2" to 2.0, ".5" to 0.5, "7." to 7.0, "1e3" to 1000.0, " 7 " to 7.0)) {
            val edited = ExcelDocument.applyEditsAndSerialize(sampleWorkbook(), mapOf(Triple(0, 0, 0) to typed))
            assertEquals(typed, CellType.NUMERIC, firstCell(edited) { it.cellType })
            assertEquals(typed, number, firstCell(edited) { it.numericCellValue }, 0.0)
        }
    }
}

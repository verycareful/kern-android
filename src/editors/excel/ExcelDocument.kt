package dev.kern.editors.excel

import dev.kern.shared.CellMerge
import dev.kern.shared.SheetCells
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.ReadingOrder
import org.apache.poi.xssf.usermodel.XSSFCell
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Apache POI bridge for .xlsx spreadsheets (XSSF). Reads every sheet for display
 * via DataFormatter, which yields the cached result for formula cells (no
 * recalculation in alpha). Saving re-opens the original workbook and applies only
 * the edited cells, so untouched cells, formulas, and formatting survive.
 *
 * Uses XSSFWorkbook directly (not WorkbookFactory, whose ServiceLoader lookup is
 * unreliable on Android). No Android/Compose dependencies, so it stays testable.
 */
object ExcelDocument {

    /** Typed text saved as a number: decimal or scientific notation, with spaces around it allowed. */
    private val DECIMAL_NUMBER = Regex("""\s*[+-]?(\d+(\.\d*)?|\.\d+)([eE][+-]?\d+)?\s*""")

    /**
     * A parsed workbook: sheet names, one display grid per sheet, merged regions per
     * sheet, and per sheet the (row, column) of every formula cell. Writing a formula
     * cell's grid text back would turn the formula into plain text.
     *
     * [rightToLeft] says of each sheet whether its first column is the rightmost one.
     * [readingOrders] has the cells whose style states an order, true for right to left;
     * Excel goes by the text of any other cell.
     */
    data class Parsed(
        val sheetNames: List<String>,
        val sheets: List<SheetCells>,
        val mergedRegions: List<List<CellMerge>>,
        val colWidths: List<Map<Int, Float>> = emptyList(),
        val rowHeights: List<Map<Int, Float>> = emptyList(),
        val formulaCells: List<Set<Pair<Int, Int>>> = emptyList(),
        val rightToLeft: List<Boolean> = emptyList(),
        val readingOrders: List<Map<Pair<Int, Int>, Boolean>> = emptyList(),
    )

    /**
     * A structural change to replay on the original workbook before applying cell
     * edits, so an inserted row/column shifts existing content (preserving formulas
     * and formatting) and the edit keys stay aligned with the displayed grid.
     */
    sealed interface StructuralOp { val sheet: Int }
    data class InsertRow(override val sheet: Int, val at: Int) : StructuralOp
    data class InsertColumn(override val sheet: Int, val at: Int) : StructuralOp

    fun read(bytes: ByteArray): Parsed {
        XSSFWorkbook(ByteArrayInputStream(bytes)).use { wb ->
            val formatter = DataFormatter()
            val names = ArrayList<String>(wb.numberOfSheets)
            val grids = ArrayList<SheetCells>(wb.numberOfSheets)
            val allMerges = ArrayList<List<CellMerge>>(wb.numberOfSheets)
            val allColWidths = ArrayList<Map<Int, Float>>(wb.numberOfSheets)
            val allRowHeights = ArrayList<Map<Int, Float>>(wb.numberOfSheets)
            val allFormulas = ArrayList<Set<Pair<Int, Int>>>(wb.numberOfSheets)
            val rightToLeft = ArrayList<Boolean>(wb.numberOfSheets)
            val allOrders = ArrayList<Map<Pair<Int, Int>, Boolean>>(wb.numberOfSheets)
            for (s in 0 until wb.numberOfSheets) {
                val sheet = wb.getSheetAt(s)
                names.add(sheet.sheetName)
                rightToLeft.add(sheet.isRightToLeft)
                allOrders.add(
                    sheet.flatMap { row -> row.mapNotNull { cell -> statedOrder(cell as XSSFCell)?.let { (cell.rowIndex to cell.columnIndex) to it } } }
                        .toMap(),
                )
                // Only the rows and cells the file lists are visited. The grid reaches the last of
                // them, or the end of a merge past it. One that only carries formatting counts, so
                // the blank rows of a form can be filled in, but holds no text.
                val cells = SheetCells.Builder()
                val rHeights = mutableMapOf<Int, Float>()
                for (row in sheet) {
                    cells.reach(row.rowNum, (row.lastCellNum - 1).coerceAtLeast(0))
                    val values = ArrayList<Pair<Int, String>>()
                    for (cell in row) {
                        if (cell.cellType != CellType.BLANK) values.add(cell.columnIndex to formatter.formatCellValue(cell))
                    }
                    if (values.isNotEmpty()) {
                        val line = Array(values.maxOf { it.first } + 1) { "" }
                        for ((c, text) in values) line[c] = text
                        cells.row(row.rowNum, line)
                    }
                    if (row.height.toInt() != -1 && row.height.toInt() != sheet.defaultRowHeight.toInt()) {
                        rHeights[row.rowNum] = row.heightInPoints * 2.66f
                    }
                }
                val merges = sheet.mergedRegions.map { m -> CellMerge(m.firstRow, m.lastRow, m.firstColumn, m.lastColumn) }
                merges.forEach { cells.reach(it.lastRow, it.lastCol) }
                val grid = cells.build()
                val cWidths = mutableMapOf<Int, Float>()
                for (c in 0 until grid.columnCount) {
                    val w = sheet.getColumnWidth(c)
                    if (w != sheet.defaultColumnWidth) {
                        cWidths[c] = w * 0.05f
                    }
                }
                grids.add(grid)
                allMerges.add(merges)
                allColWidths.add(cWidths)
                allRowHeights.add(rHeights)
                allFormulas.add(
                    sheet.flatMap { row -> row.filter { it.cellType == CellType.FORMULA }.map { it.rowIndex to it.columnIndex } }.toSet(),
                )
            }
            if (names.isEmpty()) return Parsed(listOf("Sheet1"), listOf(SheetCells.blank()), listOf(emptyList()), listOf(emptyMap()), listOf(emptyMap()))
            return Parsed(names, grids, allMerges, allColWidths, allRowHeights, allFormulas, rightToLeft, allOrders)
        }
    }

    private fun statedOrder(cell: XSSFCell): Boolean? = when (cell.cellStyle?.readingOrder) {
        ReadingOrder.RIGHT_TO_LEFT -> true
        ReadingOrder.LEFT_TO_RIGHT -> false
        else -> null
    }

    /**
     * Re-opens the original document and writes [edits] (keyed by sheet index, row,
     * col) back into the matching sheets, then returns the serialized bytes. Numeric
     * where the text is a number a cell can hold, else string. Cells/rows created on demand.
     * [readingOrders] gives the order of the edited cells that state one, so that a cell
     * in an inserted row or column is saved with its neighbour's.
     */
    fun applyEditsAndSerialize(
        originalBytes: ByteArray,
        edits: Map<Triple<Int, Int, Int>, String>,
        structuralOps: List<StructuralOp> = emptyList(),
        colWidths: Map<Pair<Int, Int>, Float> = emptyMap(),
        rowHeights: Map<Pair<Int, Int>, Float> = emptyMap(),
        readingOrders: Map<Triple<Int, Int, Int>, Boolean> = emptyMap(),
    ): ByteArray {
        XSSFWorkbook(ByteArrayInputStream(originalBytes)).use { wb ->
            // Replay inserts first so existing rows/columns shift down/right (POI moves
            // their content + styles); the gap left behind is the inserted blank.
            for (op in structuralOps) {
                if (op.sheet < 0 || op.sheet >= wb.numberOfSheets) continue
                val sheet = wb.getSheetAt(op.sheet)
                when (op) {
                    is InsertRow -> {
                        val last = sheet.lastRowNum
                        if (op.at in 0..last) sheet.shiftRows(op.at, last, 1)
                    }
                    is InsertColumn -> {
                        var maxCol = -1
                        for (r in 0..sheet.lastRowNum) {
                            val row = sheet.getRow(r) ?: continue
                            maxCol = maxOf(maxCol, row.lastCellNum - 1)
                        }
                        if (op.at in 0..maxCol) sheet.shiftColumns(op.at, maxCol, 1)
                    }
                }
            }
            // One style for each style and order it is needed with: a workbook has a limited number.
            val ordered = HashMap<Pair<Short, Boolean>, XSSFCellStyle>()
            for ((key, value) in edits) {
                val (s, r, c) = key
                if (s < 0 || s >= wb.numberOfSheets) continue
                val sheet = wb.getSheetAt(s)
                val row = sheet.getRow(r) ?: sheet.createRow(r)
                val cell = row.getCell(c) ?: row.createCell(c)
                // POI writes a value beside an inline string, and the inline string is what gets read.
                // Blanking drops it and keeps the cell's style.
                if (cell.ctCell.isSetIs) cell.setBlank()
                val number = numberIn(value)
                if (number != null) cell.setCellValue(number) else cell.setCellValue(value)
                val order = readingOrders[key]
                if (order != null && order != statedOrder(cell)) {
                    val style = cell.cellStyle
                    cell.cellStyle = ordered.getOrPut(style.index to order) {
                        wb.createCellStyle().apply {
                            cloneStyleFrom(style)
                            readingOrder = if (order) ReadingOrder.RIGHT_TO_LEFT else ReadingOrder.LEFT_TO_RIGHT
                        }
                    }
                }
            }
            for ((key, dp) in colWidths) {
                val (s, c) = key
                if (s < 0 || s >= wb.numberOfSheets) continue
                wb.getSheetAt(s).setColumnWidth(c, (dp / 0.05f).toInt())
            }
            for ((key, dp) in rowHeights) {
                val (s, r) = key
                if (s < 0 || s >= wb.numberOfSheets) continue
                val sheet = wb.getSheetAt(s)
                val row = sheet.getRow(r) ?: sheet.createRow(r)
                row.heightInPoints = dp / 2.66f
            }
            ByteArrayOutputStream().use { out ->
                wb.write(out)
                return out.toByteArray()
            }
        }
    }

    /** Null for text such as 3D or NaN, which Double parsing alone accepts, and for numbers too large to hold. */
    private fun numberIn(text: String): Double? =
        text.takeIf(DECIMAL_NUMBER::matches)?.toDouble()?.takeIf(Double::isFinite)
}

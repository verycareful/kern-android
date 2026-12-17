package dev.kern.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A row of a sheet whose cells from [filled] on are all "", so a search can stop there. */
interface SparseRow {
    val filled: Int
}

/**
 * One sheet's cells as read from a file. Each row holds its values up to its last one, and a
 * row with none holds nothing, so a sheet with a value in A1 and another a million rows down
 * costs a million references, not a million rows of strings. Seen as a list of [size] rows,
 * each a list of [columnCount] strings, with "" for a cell the file leaves empty.
 */
class SheetCells private constructor(
    private val rows: Array<Array<String>?>,
    val columnCount: Int,
) : AbstractList<List<String>>() {

    override val size: Int get() = rows.size

    override fun get(index: Int): List<String> = Row(rows[index])

    /** The text of one cell, "" where the file has none. */
    fun cell(row: Int, col: Int): String = rows.getOrNull(row)?.getOrNull(col) ?: ""

    /** The column past the last one row [row] holds a value in. */
    fun filled(row: Int): Int = rows.getOrNull(row)?.size ?: 0

    private inner class Row(private val values: Array<String>?) : AbstractList<String>(), SparseRow {
        override val size: Int get() = columnCount
        override val filled: Int get() = values?.size ?: 0
        override fun get(index: Int): String {
            if (index !in 0 until columnCount) throw IndexOutOfBoundsException()
            return values?.getOrNull(index) ?: ""
        }
    }

    /** Collects rows in any order; [build] sizes the sheet to the last row and column given. */
    class Builder {
        private val rows = HashMap<Int, Array<String>>()
        private var rowCount = 1
        private var columnCount = 1

        /** Sets row [index] to [values]: its cells from column 0, up to its last value. */
        fun row(index: Int, values: Array<String>) {
            if (values.isEmpty()) return
            rows[index] = values
            reach(index, values.size - 1)
        }

        /** Makes the sheet at least as large as the cell at [row], [col], such as the end of a merge. */
        fun reach(row: Int, col: Int) {
            if (row + 1 > rowCount) rowCount = row + 1
            if (col + 1 > columnCount) columnCount = col + 1
        }

        fun build(): SheetCells = SheetCells(Array(rowCount) { rows[it] }, columnCount)
    }

    companion object {
        /** A sheet of one empty cell. */
        fun blank(): SheetCells = Builder().build()
    }
}

/**
 * A sheet being edited: the cells as read, with the user's edits and inserted rows and columns
 * on top. Only what changed is held, in Compose state, so the grid recomposes on an edit while
 * the cells as read stay a plain, immutable [SheetCells]. Seen as a list of rows like the sheet
 * it edits, by display position.
 */
class EditableSheet(private val base: SheetCells) : AbstractList<List<String>>() {

    private val edits = mutableStateMapOf<Long, String>()

    /** For each display row with an edit, the column past its last one. */
    private val editedTo = mutableStateMapOf<Int, Int>()

    /** Display rows and columns that were inserted, ascending. */
    private var insertedRows by mutableStateOf(IntArray(0))
    private var insertedColumns by mutableStateOf(IntArray(0))

    override val size: Int get() = base.size + insertedRows.size

    val columnCount: Int get() = base.columnCount + insertedColumns.size

    override fun get(index: Int): List<String> {
        if (index !in 0 until size) throw IndexOutOfBoundsException()
        return Row(index)
    }

    operator fun get(row: Int, col: Int): String =
        edits[key(row, col)] ?: cellAt(base, insertedRows, insertedColumns, row, col)

    operator fun set(row: Int, col: Int, value: String) {
        edits[key(row, col)] = value
        if (col >= (editedTo[row] ?: 0)) editedTo[row] = col + 1
    }

    /** Inserts a blank row at display position [at]; rows from [at] on move down one. */
    fun insertRow(at: Int) {
        val moved = edits.toMap()
        edits.clear()
        moved.forEach { (k, v) -> edits[if (rowOf(k) >= at) key(rowOf(k) + 1, colOf(k)) else k] = v }
        val ends = editedTo.toMap()
        editedTo.clear()
        ends.forEach { (row, end) -> editedTo[if (row >= at) row + 1 else row] = end }
        insertedRows = inserted(insertedRows, at)
    }

    /** Inserts a blank column at display position [at]; columns from [at] on move right one. */
    fun insertColumn(at: Int) {
        val moved = edits.toMap()
        edits.clear()
        moved.forEach { (k, v) -> edits[if (colOf(k) >= at) key(rowOf(k), colOf(k) + 1) else k] = v }
        editedTo.toMap().forEach { (row, end) -> if (end > at) editedTo[row] = end + 1 }
        insertedColumns = inserted(insertedColumns, at)
    }

    /** The sheet as it stands now, which later edits do not change; for writing it out off the main thread. */
    fun frozen(): List<List<String>> = Frozen(base, edits.toMap(), insertedRows, insertedColumns, size, columnCount)

    private inner class Row(private val row: Int) : AbstractList<String>(), SparseRow {
        override val size: Int get() = columnCount

        /** Inserted columns move the cells as read right by at most their number. */
        override val filled: Int get() {
            val read = basePosition(insertedRows, row).let { if (it < 0) 0 else base.filled(it) }
            val readEnd = if (read == 0) 0 else read + insertedColumns.size
            return maxOf(readEnd, editedTo[row] ?: 0).coerceAtMost(columnCount)
        }
        override fun get(index: Int): String {
            if (index !in 0 until columnCount) throw IndexOutOfBoundsException()
            return this@EditableSheet[row, index]
        }
    }

    private class Frozen(
        private val base: SheetCells,
        private val edits: Map<Long, String>,
        private val rows: IntArray,
        private val columns: IntArray,
        override val size: Int,
        private val columnCount: Int,
    ) : AbstractList<List<String>>() {
        override fun get(index: Int): List<String> = object : AbstractList<String>() {
            override val size: Int get() = columnCount
            override fun get(col: Int): String = edits[key(index, col)] ?: cellAt(base, rows, columns, index, col)
        }
    }

    private companion object {
        /** The cell as read at a display position, "" where a row or column was inserted. */
        fun cellAt(base: SheetCells, rows: IntArray, columns: IntArray, row: Int, col: Int): String {
            val r = basePosition(rows, row)
            val c = basePosition(columns, col)
            return if (r < 0 || c < 0) "" else base.cell(r, c)
        }

        /** The position in the cells as read, or -1 for an inserted one. */
        fun basePosition(inserted: IntArray, display: Int): Int {
            if (inserted.isEmpty()) return display
            val found = inserted.binarySearch(display)
            return if (found >= 0) -1 else display - (-found - 1)
        }

        fun key(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)
        fun rowOf(key: Long): Int = (key ushr 32).toInt()
        fun colOf(key: Long): Int = key.toInt()

        /** [positions] with [at] added, and every position at or after it moved on one. */
        fun inserted(positions: IntArray, at: Int): IntArray =
            (positions.map { if (it >= at) it + 1 else it } + at).sorted().toIntArray()
    }
}

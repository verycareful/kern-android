package dev.kern.shared.ui

import dev.kern.shared.CellMerge

/**
 * Pixel positions along one axis of the spreadsheet grid: the left edge of every column, or the
 * top of every row. The edges are summed once, so an offset is an array read and the first
 * visible index is a binary search, however many columns or rows carry a size of their own.
 */
internal class GridAxis(
    val count: Int,
    private val defaultPx: Int,
    customPx: Map<Int, Int>,
) {
    private val starts = IntArray(count + 1).also { starts ->
        for (i in 0 until count) starts[i + 1] = starts[i] + (customPx[i] ?: defaultPx)
    }

    /** Where index [i] starts. Past the last index, every further one has the default size. */
    fun offset(i: Int): Int = when {
        i <= 0 -> i * defaultPx
        i <= count -> starts[i]
        else -> starts[count] + (i - count) * defaultPx
    }

    fun size(i: Int): Int = offset(i + 1) - offset(i)

    /** The total length of every index. */
    val end: Int get() = starts[count]

    /** The last index that starts at or before [position]: the one [position] falls in. */
    fun indexAt(position: Int): Int {
        var low = 0
        var high = count - 1
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (starts[mid] <= position) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    /** The indices that show in a viewport [length] pixels long that starts at [scroll], plus one past the end. */
    fun visible(scroll: Int, length: Int): IntRange {
        if (count == 0) return IntRange.EMPTY
        return indexAt(scroll)..(indexAt(scroll + length) + 1).coerceAtMost(count - 1)
    }
}

/**
 * The merged regions that reach into one window of cells, and which region each cell of that
 * window belongs to. A cell inside several regions belongs to the first one in [regions].
 */
internal class GridMerges(
    private val regions: List<CellMerge>,
    rows: IntRange,
    cols: IntRange,
) {
    /** Indices into [regions] of every region that overlaps the window, in list order. */
    val overlapping: List<Int> = regions.indices.filter { i ->
        val m = regions[i]
        m.firstRow <= rows.last && m.lastRow >= rows.first && m.firstCol <= cols.last && m.lastCol >= cols.first
    }

    private val owner = HashMap<Long, Int>().also { owner ->
        for (i in overlapping) {
            val m = regions[i]
            for (r in maxOf(m.firstRow, rows.first)..minOf(m.lastRow, rows.last)) {
                for (c in maxOf(m.firstCol, cols.first)..minOf(m.lastCol, cols.last)) {
                    owner.putIfAbsent(key(r, c), i)
                }
            }
        }
    }

    /** The index of the region that holds the cell at [row], [col], or -1 when it is in none. */
    fun indexAt(row: Int, col: Int): Int = owner[key(row, col)] ?: -1

    companion object {
        fun key(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)
    }
}

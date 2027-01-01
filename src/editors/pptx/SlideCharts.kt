// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.ChartData
import dev.kern.slidesbridge.ChartOp
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.rangeFromStart

private const val LETTERS = 26

/** The spreadsheet name of the column at [index], counted from 0: A, B, ... Z, AA. */
internal fun columnName(index: Int): String =
    if (index < LETTERS) ('A' + index).toString() else columnName(index / LETTERS - 1) + columnName(index % LETTERS)

/** What a typed cell holds: nothing, a number where all of it reads as one, else the text itself. */
internal fun cellValue(typed: String): Any? = when {
    typed.isEmpty() -> null
    else -> typed.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: typed
}

/** A cell as its field shows it: a whole number without a decimal point. */
internal fun cellText(value: Any?): String = when (value) {
    null -> ""
    is Double -> if (value % 1.0 == 0.0 && value in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) value.toLong().toString() else value.toString()
    else -> value.toString()
}

/** The block from A1 to the last cell that holds something, or null when none does. */
internal fun usedRange(data: ChartData): String? {
    val rows = data.cells.indexOfLast { row -> row.any { it != null } }
    if (rows < 0) return null
    val columns = data.cells.maxOf { row -> row.indexOfLast { it != null } }
    return data.rangeFromStart(columnName(columns), rows + 1)
}

/** The data grid and menus of the selected chart. The data is read from the engine after every change. */
class SlideCharts internal constructor(
    private val deck: () -> SlidesDeck?,
    private val slide: () -> Int?,
    private val shape: () -> Int?,
    private val change: (List<SlideEdit>) -> Boolean,
    private val report: (SlidesException) -> Unit,
) {
    /** The cell in the field, as row and column counted from 0. */
    var picked by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var text by mutableStateOf("")

    private var revision by mutableIntStateOf(0)

    fun changed() {
        revision++
    }

    fun data(): ChartData? {
        revision
        val open = deck() ?: return null
        val shown = slide() ?: return null
        val selected = shape() ?: return null
        return try {
            open.chartData(shown, selected)
        } catch (e: SlidesException) {
            report(e)
            null
        }
    }

    fun pick(row: Int, column: Int, value: Any?) {
        picked = row to column
        text = cellText(value)
    }

    fun setPicked(): Boolean {
        val (row, column) = picked ?: return false
        return apply(ChartOp.SetCell("${columnName(column)}${row + 1}", cellValue(text)))
    }

    fun apply(op: ChartOp): Boolean {
        val shown = slide() ?: return false
        val selected = shape() ?: return false
        return change(listOf(SlideEdit.Chart(shown, selected, op)))
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.word

/**
 * The widths of columns that fill [box] pixels in proportion to [weights], none narrower than
 * [least]. A column whose share would be narrower takes [least] and the others share what is
 * left; where the columns cannot all fit at [least], they run past the box. Columns are equal
 * when any of them has no weight.
 */
internal fun shareWidths(weights: List<Int>, box: Int, least: Int): List<Int> {
    val shares = if (weights.any { it <= 0 }) List(weights.size) { 1 } else weights
    val narrow = BooleanArray(shares.size)
    while (true) {
        val free = shares.indices.filterNot { narrow[it] }
        val room = box - least * (shares.size - free.size)
        val total = free.sumOf { shares[it].toLong() }
        val tooNarrow = free.filter { room.toLong() * shares[it] / total < least }
        if (tooNarrow.isNotEmpty()) {
            tooNarrow.forEach { narrow[it] = true }
            continue
        }
        val widths = IntArray(shares.size) { least }
        free.forEach { widths[it] = (room.toLong() * shares[it] / total).toInt() }
        // The pixels the division dropped go to the last free column, so the box is filled exactly.
        free.lastOrNull()?.let { last -> widths[last] += room - free.sumOf { widths[it] } }
        return widths.toList()
    }
}

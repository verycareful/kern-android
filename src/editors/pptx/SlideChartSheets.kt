// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.ChartOp
import dev.kern.slidesbridge.ChartStacking
import dev.kern.slidesbridge.LegendPlace

private const val STYLE_COUNT = 48
private val CELL_WIDTH = 84.dp

private val CLASSIC_KINDS = listOf(
    "column" to R.string.slides_chart_column,
    "bar" to R.string.slides_chart_bar,
    "line" to R.string.slides_chart_line,
    "area" to R.string.slides_chart_area,
    "pie" to R.string.slides_chart_pie,
    "doughnut" to R.string.slides_chart_doughnut,
    "scatter" to R.string.slides_chart_scatter,
    "radar" to R.string.slides_chart_radar,
    "bubble" to R.string.slides_chart_bubble,
    "stock" to R.string.slides_chart_stock,
    "surface" to R.string.slides_chart_surface,
)

/** The kinds an existing chart can be turned into. */
internal val CHANGE_KINDS = CLASSIC_KINDS

/** The kinds a new chart can be, the newer ones included. */
internal val INSERT_KINDS = CLASSIC_KINDS + listOf(
    "waterfall" to R.string.slides_chart_waterfall,
    "treemap" to R.string.slides_chart_treemap,
    "sunburst" to R.string.slides_chart_sunburst,
    "histogram" to R.string.slides_chart_histogram,
    "pareto" to R.string.slides_chart_pareto,
    "boxWhisker" to R.string.slides_chart_box_whisker,
    "funnel" to R.string.slides_chart_funnel,
)

private val STACKABLE = setOf("column", "bar", "line", "area")

private val STACKINGS = listOf(
    ChartStacking.NONE to R.string.slides_chart_side_by_side,
    ChartStacking.STACKED to R.string.slides_chart_stacked,
    ChartStacking.PERCENT to R.string.slides_chart_percent,
)

/** Picks a chart kind, and for the kinds that stack, how. */
@Composable
internal fun ChartKindSheet(kinds: List<Pair<String, Int>>, onDismiss: () -> Unit, onPick: (String, ChartStacking) -> Unit) {
    var stacking by rememberSaveable { mutableStateOf(ChartStacking.NONE) }
    ScrollingSheet(stringResource(R.string.slides_chart), onDismiss) {
        STACKINGS.forEach { (choice, label) ->
            OptionRow(stringResource(label), selected = stacking == choice) { stacking = choice }
        }
        SheetLabel(stringResource(R.string.slides_chart_kind))
        kinds.forEach { (kind, label) ->
            OptionRow(stringResource(label), selected = false) {
                onPick(kind, if (kind in STACKABLE) stacking else ChartStacking.NONE)
                onDismiss()
            }
        }
    }
}

/** The selected chart's data, kind, style and parts. */
@Composable
internal fun ChartSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onSheet: (ObjectSheet) -> Unit) {
    val charts = vm.charts
    var title by rememberSaveable { mutableStateOf("") }
    var categoryTitle by rememberSaveable { mutableStateOf("") }
    var valueTitle by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableIntStateOf(1) }
    ScrollingSheet(stringResource(R.string.slides_chart), onDismiss) {
        SheetActionRow(KernIcons.Table, stringResource(R.string.slides_chart_data), { onSheet(ObjectSheet.CHART_DATA) })
        if (vm.readOnly) return@ScrollingSheet
        SheetActionRow(KernIcons.Chart, stringResource(R.string.slides_chart_kind), { onSheet(ObjectSheet.CHART_KIND) })
        SheetActionRow(KernIcons.Arrange, stringResource(R.string.slides_chart_switch), { charts.apply(ChartOp.SwitchRowsColumns) })

        @Composable
        fun titled(label: Int, value: String, onChange: (String) -> Unit, op: (String?) -> ChartOp) {
            SheetField(stringResource(label), value, singleLine = true, onChange = onChange)
            SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { charts.apply(op(value.ifEmpty { null })) })
        }
        titled(R.string.slides_chart_title, title, { title = it }) { ChartOp.Title(it) }
        titled(R.string.slides_chart_axis_category, categoryTitle, { categoryTitle = it }) { ChartOp.AxisTitle(false, it) }
        titled(R.string.slides_chart_axis_value, valueTitle, { valueTitle = it }) { ChartOp.AxisTitle(true, it) }

        SheetLabel(stringResource(R.string.slides_chart_legend))
        val places = listOf(
            LegendPlace.RIGHT to R.string.slides_chart_right,
            LegendPlace.LEFT to R.string.slides_chart_left,
            LegendPlace.TOP to R.string.slides_chart_top,
            LegendPlace.BOTTOM to R.string.slides_chart_bottom,
            null to R.string.slides_chart_legend_none,
        )
        places.forEach { (place, label) -> OptionRow(stringResource(label), selected = false) { charts.apply(ChartOp.Legend(place)) } }
        val shows = listOf(
            R.string.slides_chart_labels_show to ChartOp.DataLabels(true),
            R.string.slides_chart_labels_hide to ChartOp.DataLabels(false),
            R.string.slides_chart_grid_show to ChartOp.Gridlines(true),
            R.string.slides_chart_grid_hide to ChartOp.Gridlines(false),
        )
        shows.forEach { (label, op) -> OptionRow(stringResource(label), selected = false) { charts.apply(op) } }
        Stepper(stringResource(R.string.slides_chart_style), style, 1..STYLE_COUNT) {
            style = it
            charts.apply(ChartOp.SetStyle(it))
        }
    }
}

/** The chart's sheet as a grid, with one empty row and column to add to. A tapped cell is typed in the field under it. */
@Composable
internal fun ChartDataSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val charts = vm.charts
    val data = charts.data() ?: return
    val columns = (data.cells.maxOfOrNull { it.size } ?: 0) + 1
    ScrollingSheet(stringResource(R.string.slides_chart_data), onDismiss) {
        Column(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            for (row in 0..data.cells.size) {
                Row {
                    for (column in 0 until columns) {
                        val value = data.cells.getOrNull(row)?.getOrNull(column)
                        val name = "${columnName(column)}${row + 1}"
                        Text(
                            cellText(value),
                            style = KernType.body,
                            color = KernTheme.colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .width(CELL_WIDTH)
                                .border(1.dp, KernTheme.colors.textMid.copy(alpha = 0.3f))
                                .background(if (charts.picked == row to column) KernTheme.colors.accentSoft else Color.Transparent)
                                .clickable { charts.pick(row, column, value) }
                                .testTag(name)
                                // The cell's name says which it is; an empty one would otherwise be silent.
                                .semantics { contentDescription = listOf(name, cellText(value)).filter { it.isNotEmpty() }.joinToString(", ") }
                                .padding(6.dp),
                        )
                    }
                }
            }
        }
        if (vm.readOnly) return@ScrollingSheet
        charts.picked?.let { (row, column) ->
            val name = "${columnName(column)}${row + 1}"
            SheetField(stringResource(R.string.slides_chart_cell, name), charts.text, singleLine = true) { charts.text = it }
            SheetActionRow(KernIcons.Check, stringResource(R.string.slides_chart_set_cell), { charts.setPicked() })
        }
        usedRange(data)?.let { range ->
            SheetActionRow(KernIcons.Chart, stringResource(R.string.slides_chart_use_range, range.substringAfter('!')), {
                charts.apply(ChartOp.SetRange(range))
            })
        }
    }
}

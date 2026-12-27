// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.slidesbridge.DiagramOp
import dev.kern.slidesbridge.ItemPlace
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow

private val CATEGORIES = mapOf(
    "list" to R.string.slides_category_list,
    "process" to R.string.slides_category_process,
    "cycle" to R.string.slides_category_cycle,
    "hierarchy" to R.string.slides_category_hierarchy,
    "relationship" to R.string.slides_category_relationship,
    "matrix" to R.string.slides_category_matrix,
    "pyramid" to R.string.slides_category_pyramid,
    "picture" to R.string.slides_category_picture,
)

/** The layouts a SmartArt can take, under their kinds. */
@Composable
internal fun DiagramGallerySheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val gallery = remember { vm.diagrams.gallery() } ?: return
    ScrollingSheet(stringResource(R.string.slides_smartart), onDismiss) {
        gallery.layouts.groupBy { it.category }.forEach { (category, layouts) ->
            SheetLabel(CATEGORIES[category]?.let { stringResource(it) } ?: category)
            layouts.forEach { layout ->
                OptionRow(layout.name, selected = false) {
                    onPick(layout.id)
                    onDismiss()
                }
            }
        }
    }
}

/** The text pane of the selected SmartArt, with its layout, colours and style. */
@Composable
internal fun DiagramSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit, onSheet: (ObjectSheet) -> Unit) {
    val diagrams = vm.diagrams
    val data = diagrams.data() ?: return
    val gallery = remember { diagrams.gallery() } ?: return
    val editable = !vm.readOnly
    ScrollingSheet(stringResource(R.string.slides_smartart), onDismiss) {
        diagrams.rows(data).forEach { (item, depth) ->
            val shown = item.text.replace('\u000B', ' ').replace('\n', ' ').ifEmpty { stringResource(R.string.slides_diagram_empty_item) }
            OptionRow("\u2003".repeat(depth) + shown, selected = item.id == diagrams.picked) { diagrams.pick(item) }
        }
        if (!editable) return@ScrollingSheet
        val picked = diagrams.picked
        if (picked != null) {
            SheetField(stringResource(R.string.slides_diagram_text), diagrams.text, singleLine = false) { diagrams.text = it }
            SheetActionRow(KernIcons.Check, stringResource(R.string.slides_diagram_set), { diagrams.apply(DiagramOp.SetText(picked, diagrams.text)) })
        }
        SheetActionRow(KernIcons.Plus, stringResource(R.string.slides_diagram_add), { diagrams.apply(DiagramOp.Add(picked, ItemPlace.AFTER, "")) })
        if (picked != null) {
            val actions = listOf(
                R.string.slides_diagram_add_below to DiagramOp.Add(picked, ItemPlace.BELOW, ""),
                R.string.slides_diagram_up to DiagramOp.Move(picked, -1),
                R.string.slides_diagram_down to DiagramOp.Move(picked, 1),
                R.string.slides_diagram_promote to DiagramOp.Promote(picked),
                R.string.slides_diagram_demote to DiagramOp.Demote(picked),
                R.string.slides_diagram_remove to DiagramOp.Remove(picked),
            )
            actions.forEach { (label, op) -> OptionRow(stringResource(label), selected = false) { diagrams.apply(op) } }
        }
        SheetActionRow(KernIcons.Layout, stringResource(R.string.slides_diagram_layout), { onSheet(ObjectSheet.SMARTART_CHANGE) })
        SheetLabel(stringResource(R.string.slides_diagram_colours))
        gallery.colours.forEach { look ->
            OptionRow(look.name, selected = look.id == data.colours) { diagrams.apply(DiagramOp.SetColours(look.id)) }
        }
        SheetLabel(stringResource(R.string.slides_diagram_style))
        gallery.styles.forEach { look ->
            OptionRow(look.name, selected = look.id == data.style) { diagrams.apply(DiagramOp.SetStyle(look.id)) }
        }
        SheetActionRow(KernIcons.Arrange, stringResource(R.string.slides_diagram_reverse), { diagrams.apply(DiagramOp.Reverse) })
        SheetActionRow(KernIcons.Insert, stringResource(R.string.slides_diagram_shapes), {
            diagrams.apply(DiagramOp.ToShapes)
            onDismiss()
        }, modifier = Modifier.padding(bottom = 4.dp))
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.DocumentGeometry
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.ScrollingText

/** A button beside the tabs, such as Create and Open in the file list. */
data class TabAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** Where the reader is in a file, at the bottom edge: sheets by name, or pages and chapters by number. */
sealed interface FileTabs

/**
 * The tabs of a screen: [labels] with the [selected] one marked, and the [actions] beside them.
 * At the side of a landscape screen there is room only for a counter, which opens the list of
 * every label under [listLabel].
 */
data class TabSet(
    val labels: List<String>,
    val selected: Int,
    val onSelect: (Int) -> Unit,
    val actions: List<TabAction> = emptyList(),
    val listLabel: String? = null,
) : FileTabs

/**
 * The pages or chapters of a file, stepped through one at a time. [counter] says which of
 * [count] is shown, [index] counting from 0, and a tap on it runs [onGoTo]. [contents] lists
 * them all, where they have names. [rightToLeft] is for a book whose pages turn that way;
 * null leaves the arrows the way the app reads.
 */
data class Pager(
    val counter: String,
    val index: Int,
    val count: Int,
    val hue: Color,
    val previousLabel: String,
    val nextLabel: String,
    val goToLabel: String,
    val onStep: (Int) -> Unit,
    val onGoTo: () -> Unit,
    val contents: TabAction? = null,
    val rightToLeft: Boolean? = null,
) : FileTabs

private enum class TabSlot { PROBE, ROW }

/**
 * Tabs at the bottom edge, or a counter for the strip at the side of a landscape screen. The
 * actions show their labels where there is room and their icons alone where there is not.
 */
@Composable
fun BottomTabs(tabs: FileTabs, modifier: Modifier = Modifier, vertical: Boolean = false) {
    when (tabs) {
        is TabSet -> NamedTabs(tabs, modifier, vertical)
        is Pager -> {
            val rightToLeft = tabs.rightToLeft
            val pager = @Composable { PagerTabs(tabs, modifier, vertical) }
            if (rightToLeft == null) pager() else DocumentGeometry(rightToLeft, pager)
        }
    }
}

/** The arrows and counter of a [Pager], in a row or [vertical] for the strip. */
@Composable
private fun PagerTabs(pager: Pager, modifier: Modifier, vertical: Boolean) {
    val previous = @Composable {
        KernIconButton(KernIcons.ChevronLeft, pager.previousLabel, { pager.onStep(pager.index - 1) }, enabled = pager.index > 0)
    }
    val next = @Composable {
        KernIconButton(KernIcons.Chevron, pager.nextLabel, { pager.onStep(pager.index + 1) }, enabled = pager.index < pager.count - 1)
    }
    val contents = @Composable {
        pager.contents?.let { KernIconButton(it.icon, it.label, it.onClick, tint = pager.hue) }
    }
    val counter = @Composable { text: String ->
        Box(
            Modifier
                .clip(RoundedCornerShape(KernRadius.field))
                .clickable(enabled = pager.count > 0, onClickLabel = pager.goToLabel, role = Role.Button, onClick = pager.onGoTo)
                .heightIn(min = 42.dp)
                .widthIn(min = 56.dp)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = KernType.meta, color = pager.hue, maxLines = 1)
        }
    }
    if (vertical) {
        Column(modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            contents()
            previous()
            counter(stringResource(R.string.tabs_counter, pager.index + 1, pager.count))
            next()
        }
        return
    }
    // The same room on both sides keeps the counter in the middle with or without the contents button.
    Row(modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp)) { contents() }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            previous()
            counter(pager.counter)
            next()
        }
        Spacer(Modifier.size(42.dp))
    }
}

@Composable
private fun NamedTabs(tabs: TabSet, modifier: Modifier, vertical: Boolean) {
    if (vertical) {
        Column(modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            TabCounter(tabs)
            tabs.actions.forEach { ActionButton(it, labelled = false) }
        }
        return
    }
    SubcomposeLayout(modifier) { constraints ->
        // How wide everything is with its label, to choose between labels and icons alone.
        // It is measured and never shown, so a screen reader is not told of it.
        val natural = subcompose(TabSlot.PROBE) {
            Box(Modifier.clearAndSetSemantics {}) { TabsRow(tabs, labelled = true, scrolls = false) }
        }
            .first().measure(Constraints()).width
        val labelled = natural <= constraints.maxWidth
        val row = subcompose(TabSlot.ROW) { TabsRow(tabs, labelled, scrolls = true) }
            .first().measure(constraints.copy(minWidth = constraints.maxWidth, minHeight = 0))
        layout(row.width, row.height) { row.placeRelative(0, 0) }
    }
}

@Composable
private fun TabsRow(tabs: TabSet, labelled: Boolean, scrolls: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .then(if (scrolls) Modifier.weight(1f).horizontalScroll(rememberScrollState()) else Modifier)
                .selectableGroup(),
        ) {
            tabs.labels.forEachIndexed { index, label -> Tab(label, index == tabs.selected) { tabs.onSelect(index) } }
        }
        Row(
            Modifier.padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.actions.forEach { ActionButton(it, labelled) }
        }
    }
}

/** Which tab of how many is shown; a tap opens the list of them all. */
@Composable
private fun TabCounter(tabs: TabSet) {
    val colors = KernTheme.colors
    var listOpen by rememberSaveable { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(KernRadius.field))
            .clickable(role = Role.Button) { listOpen = true }
            .semantics { tabs.listLabel?.let { contentDescription = it } }
            .heightIn(min = 48.dp)
            .widthIn(min = 56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.tabs_counter, tabs.selected + 1, tabs.labels.size),
            style = KernType.meta,
            color = colors.accent,
            maxLines = 1,
        )
    }
    if (!listOpen) return
    KernBottomSheet(onDismiss = { listOpen = false }, title = tabs.listLabel) {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
            tabs.labels.forEachIndexed { index, label ->
                val selected = index == tabs.selected
                Box(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, role = Role.Tab) {
                            listOpen = false
                            tabs.onSelect(index)
                        }
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                ) {
                    ScrollingText(
                        label,
                        style = KernType.body.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (selected) colors.accent else colors.textMid,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Tab(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = KernTheme.colors
    Box(
        Modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .widthIn(min = 64.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        val style = KernType.chip.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        Text(label, style = style, color = if (selected) colors.accent else colors.textMid, maxLines = 1)
    }
}

@Composable
private fun ActionButton(action: TabAction, labelled: Boolean) {
    val colors = KernTheme.colors
    Row(
        Modifier
            .clip(RoundedCornerShape(KernRadius.field))
            .background(colors.accentSoft)
            .clickable(onClick = action.onClick)
            .heightIn(min = 42.dp)
            .widthIn(min = 42.dp)
            .padding(horizontal = if (labelled) 14.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Icon(action.icon, contentDescription = if (labelled) null else action.label, tint = colors.accent, modifier = Modifier.size(19.dp))
        if (labelled) Text(action.label, style = KernType.chip, color = colors.accent, maxLines = 1)
    }
}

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.DocumentGeometry
import dev.kern.shared.ui.ScrollingText
import dev.kern.shared.ui.ToolbarButton
import dev.kern.shared.ui.ToolbarSeparator

/**
 * One tool. A null [action] is a tool that cannot work on this file, which is not drawn;
 * [enabled] greys out one that works and has nothing to do now. [rightToLeft] is for a tool
 * whose icon points the way the file's own text reads, such as indent; null points it the
 * way the app reads.
 */
data class Tool(
    val icon: ImageVector,
    val description: String,
    val action: (() -> Unit)?,
    val label: String? = null,
    val active: Boolean = false,
    val enabled: Boolean = true,
    val rightToLeft: Boolean? = null,
)

/** The groups that have a tool to draw, without the tools that cannot work. */
internal fun drawnTools(groups: List<List<Tool>>): List<List<Tool>> =
    groups.map { group -> group.filter { it.action != null } }.filter { it.isNotEmpty() }

/**
 * The tools of a file, with a separator between groups: a row that scrolls sideways, or
 * [vertical] for the strip at the side of a landscape screen.
 */
@Composable
fun ToolRow(groups: List<List<Tool>>, modifier: Modifier = Modifier, vertical: Boolean = false) {
    val drawn = drawnTools(groups)
    if (vertical) {
        Column(
            modifier.verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            drawn.forEachIndexed { index, group ->
                if (index > 0) Box(Modifier.padding(vertical = 6.dp).width(20.dp).height(1.dp).background(KernTheme.colors.borderSoft))
                group.forEach { if (it.label == null) ToolButton(it) else StackedToolButton(it) }
            }
        }
    } else {
        Row(
            modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            drawn.forEachIndexed { index, group ->
                if (index > 0) ToolbarSeparator()
                group.forEach { ToolButton(it) }
            }
        }
    }
}

@Composable
private fun ToolButton(tool: Tool) {
    val action = tool.action ?: return
    Pointed(tool.rightToLeft) {
        ToolbarButton(tool.icon, tool.description, action, label = tool.label, active = tool.active, enabled = tool.enabled)
    }
}

/** [content] with its icons pointing the way [rightToLeft] says, or the way the app reads. */
@Composable
private fun Pointed(rightToLeft: Boolean?, content: @Composable () -> Unit) {
    if (rightToLeft == null) content() else DocumentGeometry(rightToLeft, content)
}

/** A tool with a label in the narrow side strip: the label sits under the icon, where it has the width. */
@Composable
private fun StackedToolButton(tool: Tool) {
    val action = tool.action ?: return
    val colors = KernTheme.colors
    val tint = when {
        !tool.enabled -> colors.textDim.copy(alpha = 0.45f)
        tool.active -> colors.accent
        else -> colors.textMid
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(KernRadius.innerSmall))
            .background(if (tool.active) colors.accentSoft else Color.Transparent)
            .clickable(enabled = tool.enabled, onClick = action)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Pointed(tool.rightToLeft) { Icon(tool.icon, contentDescription = tool.description, tint = tint, modifier = Modifier.size(20.dp)) }
        ScrollingText(tool.label.orEmpty(), style = KernType.chip, color = tint)
    }
}

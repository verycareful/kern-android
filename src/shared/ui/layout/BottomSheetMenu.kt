// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.SheetActionRow

/**
 * A row of a [BottomSheetMenu]. A row whose [action] is null cannot work on this file and is
 * not drawn.
 */
data class SheetItem(
    val icon: ImageVector,
    val label: String,
    val action: (() -> Unit)?,
    val sublabel: String? = null,
    val danger: Boolean = false,
)

/**
 * A menu as a sheet from the bottom. A row runs its action and leaves the sheet as it is, so
 * the action closes it or moves on to the next step.
 */
@Composable
fun BottomSheetMenu(items: List<SheetItem>, onDismiss: () -> Unit, title: String? = null) {
    KernBottomSheet(onDismiss = onDismiss, title = title) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (item in items) {
                val action = item.action ?: continue
                SheetActionRow(item.icon, item.label, action, sublabel = item.sublabel, danger = item.danger)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** A row of a sheet of choices. The one in force is tinted and ticked. */
@Composable
fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = KernTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            style = KernType.body,
            color = if (selected) colors.accent else colors.text,
            modifier = Modifier.weight(1f),
        )
        if (selected) Text("✓", style = KernType.body, color = colors.accent)
    }
}

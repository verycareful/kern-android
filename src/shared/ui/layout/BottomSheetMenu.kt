// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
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

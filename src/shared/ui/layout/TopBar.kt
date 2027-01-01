// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.KernTopBar

/**
 * The top bar of a file: back, the name with its save state under it, the file's own [actions]
 * such as Find and the Edit and Preview switch, and Save. A tap on the name opens the file's
 * sheet through [onName].
 */
@Composable
fun FileTopBar(
    name: String,
    dirty: Boolean,
    hue: Color,
    onBack: () -> Unit,
    onName: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    canSave: Boolean = dirty,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = KernTheme.colors
    KernTopBar(
        title = name,
        modifier = modifier,
        monoTitle = true,
        formatColor = hue,
        subtitle = stringResource(if (dirty) R.string.editor_unsaved_changes else R.string.editor_saved),
        subtitleColor = if (dirty) colors.accent else null,
        onBack = onBack,
        onTitleClick = onName,
        titleClickLabel = stringResource(R.string.file_options),
        actions = {
            actions()
            KernIconButton(
                KernIcons.Save,
                stringResource(R.string.editor_save),
                onClick = onSave,
                enabled = canSave,
                tint = if (canSave) colors.accent else null,
            )
        },
    )
}

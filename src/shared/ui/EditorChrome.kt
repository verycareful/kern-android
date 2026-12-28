// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui

import android.net.Uri
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.kern.shared.find.FindTarget
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.layout.FileScaffold
import dev.kern.shared.ui.layout.FileTabs
import dev.kern.shared.ui.layout.FileTopBar
import dev.kern.shared.ui.layout.HidingBars
import dev.kern.shared.ui.layout.SheetItem
import dev.kern.shared.ui.layout.Tool
import dev.kern.shared.ui.layout.rememberFileActions
import dev.kern.i18n.UiText
import dev.kern.i18n.asString

/**
 * The chrome of the document and slide editors, on [FileScaffold]: the top bar with save
 * state, back and Save, with Save As, sharing and details behind the name, find under it,
 * loading and error handling, and the file's tools and tabs at the bottom. The host wires
 * its ViewModel via callbacks.
 *
 * @param file the open file, for sharing and details; null when there is none.
 * @param hue the file-format identity colour (title square, save-state).
 * @param find the editor's side of find and replace: adds the magnifier left of Save and
 *        the [FindBar] under the top bar.
 * @param actions the file's own actions in the top bar, left of Find.
 * @param notices what stays under the top bar, such as the problems of a file.
 * @param picked what was picked, above the tools.
 * @param tools the file's tools, in groups.
 * @param tabs sheets, slides, pages or chapters, at the bottom edge.
 * @param sheetItems the file's own rows in the sheet behind its name.
 * @param onDiscard told when the user leaves and gives up the unsaved changes.
 * @param saveAsNew the open file is never written, so Save opens Save As and works with nothing changed.
 * @param fileMimeType the type of the open file, where Save As writes another.
 * @param bars the bars of a page that is read, which a tap hides; null where they stay.
 * @param content rendered only once loaded. It is given the room the bars lie over when
 *        [bars] is set, and no padding otherwise.
 */
@Composable
fun EditorChrome(
    title: String,
    file: Uri?,
    dirty: Boolean,
    loading: Boolean,
    error: UiText?,
    hue: Color,
    onSave: (onResult: (Boolean, UiText?) -> Unit) -> Unit,
    exportMimeType: String,
    exportFileName: String,
    onExportToUri: (Uri, onResult: (Boolean, UiText?) -> Unit) -> Unit,
    find: FindTarget? = null,
    actions: (@Composable () -> Unit)? = null,
    notices: @Composable () -> Unit = {},
    picked: (@Composable () -> Unit)? = null,
    tools: List<List<Tool>> = emptyList(),
    tabs: FileTabs? = null,
    bars: HidingBars? = null,
    sheetItems: List<SheetItem> = emptyList(),
    onDiscard: () -> Unit = {},
    saveAsNew: Boolean = false,
    fileMimeType: String = exportMimeType,
    content: @Composable (PaddingValues) -> Unit,
) {
    UnsavedChangesGuard(dirty, onDiscard)
    val snackbar = remember { SnackbarHostState() }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val colors = KernTheme.colors
    val fileActions = rememberFileActions(
        snackbar, title, file, dirty, exportMimeType, exportFileName, onSave, onExportToUri, sheetItems, saveAsNew, fileMimeType,
    )
    val ready = !loading && error == null

    FileScaffold(
        // Not the camera cutout: each editor decides how its content meets it.
        topBar = {
            Column {
                FileTopBar(
                    name = title,
                    dirty = dirty,
                    hue = hue,
                    onBack = { backDispatcher?.onBackPressed() },
                    onName = fileActions.openSheet,
                    onSave = fileActions.save,
                    canSave = dirty || saveAsNew,
                ) {
                    if (ready) actions?.invoke()
                    find?.let { FindButton(it) }
                }
                find?.let { FindBar(it) }
            }
        },
        notices = { if (ready) notices() },
        picked = picked.takeIf { ready },
        tools = if (ready) tools else emptyList(),
        tabs = tabs.takeIf { ready },
        bars = bars,
        dirty = dirty,
        finding = find?.find?.typing == true,
        snackbar = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = colors.accent)
                error != null -> Text(
                    text = error.asString(),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = maxOf(24.dp, cutoutSide()), vertical = 24.dp),
                    color = colors.danger,
                )
                else -> content(padding)
            }
        }
    }
}

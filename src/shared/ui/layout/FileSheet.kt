// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.asString
import dev.kern.i18n.uiText
import dev.kern.shared.io.shareFile
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.FileInfoSheet
import dev.kern.shared.ui.KernIcons
import kotlinx.coroutines.launch

/**
 * The sheet behind a file's name: Save As, Share a Copy and File Info. Save As works on an
 * unchanged file too. Sharing hands over the saved file, so the row says when edits are not in
 * it. A screen with no [uri] has no file to share or describe. [more] are the file's own rows.
 */
@Composable
fun FileSheet(
    name: String,
    uri: Uri?,
    dirty: Boolean,
    onSaveAs: () -> Unit,
    onShare: (Uri) -> Unit,
    onDismiss: () -> Unit,
    more: List<SheetItem> = emptyList(),
) {
    var showingInfo by rememberSaveable { mutableStateOf(false) }
    if (showingInfo && uri != null) {
        FileInfoSheet(uri, onDismiss)
        return
    }
    BottomSheetMenu(
        title = name,
        onDismiss = onDismiss,
        items = listOf(
            SheetItem(
                KernIcons.Download,
                stringResource(R.string.editor_save_as),
                { onDismiss(); onSaveAs() },
                sublabel = stringResource(R.string.editor_save_as_hint),
            ),
            SheetItem(
                KernIcons.Share,
                stringResource(R.string.browser_action_share),
                uri?.let { { onDismiss(); onShare(it) } },
                sublabel = if (dirty) stringResource(R.string.file_share_unsaved) else null,
            ),
            SheetItem(
                KernIcons.Info,
                stringResource(R.string.browser_action_info),
                uri?.let { { showingInfo = true } },
                sublabel = stringResource(R.string.file_info_hint),
            ),
        ) + more.map { item -> item.copy(action = item.action?.let { action -> { onDismiss(); action() } }) },
    )
}

/** What the top bar of a file does: [save] writes it in place, [openSheet] shows the sheet behind its name. */
class FileActions(val save: () -> Unit, val openSheet: () -> Unit)

/**
 * The saving, Save As and sharing of an open file, with the sheet behind its name and the
 * dialog that says why a save failed. Messages show on [snackbar]. A file that is never
 * written ([saveAsNew]) is saved by Save As, so Save opens it.
 */
@Composable
fun rememberFileActions(
    snackbar: SnackbarHostState,
    name: String,
    file: Uri?,
    dirty: Boolean,
    exportMimeType: String,
    exportFileName: String,
    onSave: (onResult: (Boolean, UiText?) -> Unit) -> Unit,
    onExportToUri: (Uri, onResult: (Boolean, UiText?) -> Unit) -> Unit,
    more: List<SheetItem> = emptyList(),
    saveAsNew: Boolean = false,
    /** The type of the file as it is, which a share names; Save As may write another. */
    fileMimeType: String = exportMimeType,
): FileActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedText = stringResource(R.string.editor_saved)
    val shareFailedText = stringResource(R.string.file_share_failed)
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var failure by remember { mutableStateOf<UiText?>(null) }

    fun report(ok: Boolean, message: UiText?, unexplained: Int) {
        if (ok) scope.launch { snackbar.showSnackbar(savedText) }
        else failure = message ?: uiText(unexplained)
    }

    val saveAs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(exportMimeType),
    ) { target ->
        if (target != null) onExportToUri(target) { ok, message -> report(ok, message, R.string.editor_unknown_error) }
    }

    if (sheetOpen) {
        FileSheet(
            name = name,
            uri = file,
            dirty = dirty,
            onSaveAs = { saveAs.launch(exportFileName) },
            onShare = { if (!shareFile(context, it, fileMimeType)) scope.launch { snackbar.showSnackbar(shareFailedText) } },
            onDismiss = { sheetOpen = false },
            more = more,
        )
    }

    failure?.let { reason ->
        AlertDialog(
            onDismissRequest = { failure = null },
            containerColor = KernTheme.colors.surface,
            title = { Text(stringResource(R.string.editor_save_failed)) },
            text = { Text(reason.asString()) },
            confirmButton = {
                TextButton(onClick = { failure = null }) {
                    Text(stringResource(R.string.common_ok), color = KernTheme.colors.accent)
                }
            },
        )
    }

    return FileActions(
        save = {
            if (saveAsNew) {
                saveAs.launch(exportFileName)
            } else {
                onSave { ok, message -> report(ok, message, R.string.editor_read_only) }
            }
        },
        openSheet = { sheetOpen = true },
    )
}

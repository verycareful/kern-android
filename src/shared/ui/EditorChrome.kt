package dev.kern.shared.ui

import android.net.Uri
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.kern.shared.find.FindTarget
import dev.kern.shared.theme.KernTheme
import kotlinx.coroutines.launch
import dev.kern.R
import androidx.compose.ui.res.stringResource
import dev.kern.i18n.uiText
import dev.kern.i18n.UiText
import dev.kern.i18n.asString

/**
 * Shared editor chrome: a titled top bar with save-state subtitle, back, Save, and
 * Export (Save-as) actions, an optional bottom toolbar, plus loading/error handling
 * and a content slot. Reused by the document and slide editors; the host wires its
 * ViewModel via callbacks.
 *
 * @param hue the file-format identity colour (title square, save-state).
 * @param toolbar optional bottom toolbar (e.g. an [EditorToolbar]).
 * @param find the editor's side of find and replace: adds the magnifier left of Save and
 *        the [FindBar] under the top bar.
 * @param showFindButton whether the magnifier is shown; an editor that opens find from its own
 *        menu hides it and keeps the [FindBar].
 * @param content rendered only once loaded; receives a Modifier carrying the
 *        scaffold inset padding to use as its root.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorChrome(
    title: String,
    dirty: Boolean,
    loading: Boolean,
    error: UiText?,
    hue: Color,
    onSave: (onResult: (Boolean, UiText?) -> Unit) -> Unit,
    exportMimeType: String,
    exportFileName: String,
    onExportToUri: (Uri, onResult: (Boolean, UiText?) -> Unit) -> Unit,
    toolbar: (@Composable () -> Unit)? = null,
    find: FindTarget? = null,
    showFindButton: Boolean = true,
    extraActions: (@Composable () -> Unit)? = null,
    content: @Composable (Modifier) -> Unit,
) {
    UnsavedChangesGuard(dirty)
    val snackbar = remember { SnackbarHostState() }
    var errorDialog by remember { mutableStateOf<Pair<UiText, UiText>?>(null) }
    val scope = rememberCoroutineScope()
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val colors = KernTheme.colors
    val exportedText = stringResource(R.string.editor_exported)
    val savedText = stringResource(R.string.editor_saved)

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(exportMimeType),
    ) { uri ->
        if (uri != null) {
            onExportToUri(uri) { ok, msg ->
                if (ok) scope.launch { snackbar.showSnackbar(exportedText) }
                else errorDialog = uiText(R.string.editor_export_failed) to (msg ?: uiText(R.string.editor_unknown_error))
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = colors.bg,
        // Not the camera cutout: each editor decides how its content meets it.
        contentWindowInsets = WindowInsets.systemBars,
        topBar = {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))) {
            KernTopBar(
                title = title,
                monoTitle = true,
                formatColor = hue,
                subtitle = stringResource(if (dirty) R.string.editor_unsaved_changes else R.string.editor_saved_on_device),
                subtitleColor = if (dirty) colors.accent else null,
                onBack = { backDispatcher?.onBackPressed() },
                actions = {
                    extraActions?.invoke()
                    if (showFindButton) find?.let { FindButton(it) }
                    KernIconButton(
                        KernIcons.Save,
                        stringResource(R.string.editor_save),
                        onClick = {
                            onSave { ok, msg ->
                                if (ok) scope.launch { snackbar.showSnackbar(savedText) }
                                else errorDialog = uiText(R.string.editor_save_failed) to (msg ?: uiText(R.string.editor_read_only))
                            }
                        },
                        enabled = dirty,
                        tint = if (dirty) colors.accent else null,
                    )
                    KernIconButton(KernIcons.Download, stringResource(R.string.editor_export_copy), onClick = { exportLauncher.launch(exportFileName) })
                },
            )
            find?.let { FindBar(it) }
            }
        },
        bottomBar = { toolbar?.invoke() },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = colors.accent)
                error != null -> Text(
                    text = error.asString(),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = maxOf(24.dp, cutoutSide()), vertical = 24.dp),
                    color = colors.danger,
                )
                else -> content(Modifier.fillMaxSize())
            }
        }
    }

    errorDialog?.let { (dialogTitle, body) ->
        AlertDialog(
            onDismissRequest = { errorDialog = null },
            containerColor = colors.surface,
            title = { Text(dialogTitle.asString()) },
            text = { Text(body.asString()) },
            confirmButton = { TextButton(onClick = { errorDialog = null }) { Text(stringResource(R.string.common_ok), color = colors.accent) } },
        )
    }
}

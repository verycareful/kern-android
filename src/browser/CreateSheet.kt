// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.i18n.UiText
import dev.kern.i18n.asString
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.FileBadge
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import java.io.File
import kotlinx.coroutines.launch

internal const val CREATE_NAME_TAG = "createName"

/** A folder a new file can go in, shown by [label], such as `Documents/Notes`. */
data class CreateFolder(val directory: File, val label: String)

/**
 * The Create sheet: first the kind of file, then its name and folder. The file is named before
 * anything is typed into it. A name that is refused stays in the field with the reason under it.
 *
 * @param folders where a file can go, the one to start with first.
 * @param create makes the file; [onCreated] is called with it.
 */
@Composable
fun CreateSheet(
    folders: List<CreateFolder>,
    create: suspend (NewFileKind, File, String) -> NewFileResult,
    onCreated: (NewFileResult.Created) -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf<NewFileKind?>(null) }
    var typed by rememberSaveable { mutableStateOf("") }
    var folderPath by rememberSaveable { mutableStateOf("") }
    var choosingFolder by rememberSaveable { mutableStateOf(false) }
    var refusal by remember { mutableStateOf<UiText?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val untitled = stringResource(R.string.create_untitled)
    val folder = folders.firstOrNull { it.directory.path == folderPath } ?: folders.firstOrNull()

    val chosen = kind
    val title = when {
        chosen == null -> stringResource(R.string.create_title)
        choosingFolder -> stringResource(R.string.create_folder)
        else -> stringResource(R.string.create_new_title, stringResource(chosen.labelRes))
    }
    KernBottomSheet(onDismiss = onDismiss, title = title) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when {
                chosen == null -> for (option in NewFileKind.entries) {
                    SheetActionRow(
                        KernIcons.Doc,
                        stringResource(option.labelRes),
                        onClick = {
                            kind = option
                            typed = untitled
                            refusal = null
                        },
                        sublabel = if (option == NewFileKind.TEXT) {
                            stringResource(R.string.create_text_or_code_hint)
                        } else {
                            ".${option.extension}"
                        },
                        trailing = { FileBadge(option.format, size = 30.dp) },
                    )
                }

                choosingFolder -> for (option in folders) {
                    SheetActionRow(
                        KernIcons.Folder,
                        option.label,
                        onClick = {
                            folderPath = option.directory.path
                            choosingFolder = false
                            refusal = null
                        },
                        trailing = {
                            if (option == folder) {
                                Icon(KernIcons.Check, contentDescription = null, tint = KernTheme.colors.accent, modifier = Modifier.size(18.dp))
                            }
                        },
                    )
                }

                folder != null -> {
                    fun submit() {
                        if (creating) return
                        creating = true
                        scope.launch {
                            val result = create(chosen, folder.directory, typed)
                            creating = false
                            when (result) {
                                is NewFileResult.Created -> onCreated(result)
                                is NewFileResult.Refused -> refusal = result.reason
                            }
                        }
                    }
                    NameField(chosen, typed, onChange = { typed = it; refusal = null }, onDone = ::submit)
                    refusal?.let {
                        Text(
                            it.asString(),
                            style = KernType.caption,
                            color = KernTheme.colors.danger,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                        )
                    }
                    SheetActionRow(
                        KernIcons.Folder,
                        stringResource(R.string.create_folder),
                        onClick = { choosingFolder = true },
                        sublabel = folder.label,
                    )
                    CreateButton(enabled = !creating, onClick = ::submit)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun NameField(kind: NewFileKind, typed: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val colors = KernTheme.colors
    val label = stringResource(R.string.create_name)
    // The suggested name starts selected, so typing replaces it.
    var value by remember(kind) { mutableStateOf(TextFieldValue(typed, TextRange(0, typed.length))) }
    Text(label, style = KernType.caption, color = colors.textMid, modifier = Modifier.padding(horizontal = 22.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp)
            .heightIn(min = 46.dp)
            .border(1.dp, colors.border, RoundedCornerShape(KernRadius.field))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = {
                value = it
                if (it.text != typed) onChange(it.text)
            },
            singleLine = true,
            textStyle = KernType.body.copy(color = colors.text, fontWeight = FontWeight.Normal),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.weight(1f).testTag(CREATE_NAME_TAG).semantics { contentDescription = label },
        )
        if (kind != NewFileKind.TEXT) {
            Text(".${kind.extension}", style = KernType.meta, color = colors.textDim)
        }
    }
}

@Composable
private fun CreateButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = KernTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(KernRadius.field))
            .background(colors.accent)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 46.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.browser_create), style = KernType.body, color = colors.accentOn)
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType

internal const val PASSWORD_FIELD_TAG = "slidePassword"
internal const val PASSWORD_REPEAT_TAG = "slidePasswordRepeat"

/** Asks for the password of a protected deck. Closing the sheet gives up. */
@Composable
internal fun PasswordSheet(question: PasswordQuestion) {
    // Never saved with the screen's state, so the password does not reach the disk.
    var password by remember(question) { mutableStateOf("") }
    ScrollingSheet(stringResource(R.string.slides_password_title), { question.answer(null) }) {
        SheetLine(stringResource(R.string.slides_password_body))
        if (question.wrong) SheetLine(stringResource(R.string.slides_password_wrong), danger = true)
        PasswordField(password, { password = it }, stringResource(R.string.slides_password_title), PASSWORD_FIELD_TAG)
        ConfirmButtons(stringResource(R.string.slides_password_open), password.isNotEmpty(), { question.answer(password) }) {
            question.answer(null)
        }
    }
}

/** Takes a new password twice, so that a slip of the finger does not lock the user out. */
@Composable
internal fun NewPasswordSheet(change: Boolean, onSet: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val title = stringResource(if (change) R.string.slides_password_change else R.string.slides_password_set)
    ScrollingSheet(title, onDismiss) {
        SheetLine(stringResource(R.string.slides_password_set_body))
        PasswordField(password, { password = it }, stringResource(R.string.slides_password_title), PASSWORD_FIELD_TAG)
        PasswordField(repeat, { repeat = it }, stringResource(R.string.slides_password_repeat), PASSWORD_REPEAT_TAG)
        if (repeat.isNotEmpty() && repeat != password) {
            SheetLine(stringResource(R.string.slides_password_mismatch), danger = true)
        }
        ConfirmButtons(title, password.isNotEmpty() && password == repeat, { onSet(password) }, onDismiss)
    }
}

@Composable
internal fun RemovePasswordDialog(onRemove: () -> Unit, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.slides_password_remove), style = KernType.sectionTitle, color = colors.text) },
        text = { Text(stringResource(R.string.slides_password_remove_body), style = KernType.body, color = colors.textMid) },
        confirmButton = {
            TextButton(onClick = onRemove) { Text(stringResource(R.string.slides_password_remove), color = colors.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = colors.textMid) }
        },
    )
}

@Composable
private fun SheetLine(text: String, danger: Boolean = false) {
    val colors = KernTheme.colors
    Text(
        text,
        style = KernType.body,
        color = if (danger) colors.danger else colors.textMid,
        modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, tag: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp).testTag(tag),
    )
}

@Composable
private fun ConfirmButtons(confirm: String, enabled: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = KernTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), color = colors.textMid) }
        TextButton(onClick = onConfirm, enabled = enabled) {
            Text(confirm, color = if (enabled) colors.accent else colors.textMid)
        }
    }
}

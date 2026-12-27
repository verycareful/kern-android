// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow

/** [value] with [typed] in place of its selection, the caret after it. */
internal fun typedInto(value: TextFieldValue, typed: String): TextFieldValue {
    val start = value.selection.min
    val text = value.text.replaceRange(start, value.selection.max, typed)
    return TextFieldValue(text, TextRange(start + typed.length))
}

/** The equation field with its palette, kept short so that the slide above shows the equation as it is typed. */
@Composable
internal fun EquationSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val equations = vm.equations
    var field by remember { mutableStateOf(TextFieldValue(equations.text, TextRange(equations.text.length))) }
    fun typed(value: TextFieldValue) {
        val changed = value.text != field.text
        field = value
        if (changed) equations.write(value.text)
    }
    fun leave() {
        equations.leave()
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_equation), ::leave) {
        val label = stringResource(R.string.slides_equation_text)
        SheetLabel(label)
        OutlinedTextField(
            value = field,
            onValueChange = ::typed,
            textStyle = KernType.body.copy(color = KernTheme.colors.text),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).testTag("equation"),
        )
        equations.refused?.let {
            Text(
                stringResource(R.string.slides_equation_refused, it),
                style = KernType.meta,
                color = KernTheme.colors.textMid,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
            EQUATION_SYMBOLS.forEach { (key, types) ->
                TextButton(onClick = { typed(typedInto(field, types)) }) {
                    Text(key, style = KernType.body, color = KernTheme.colors.accent)
                }
            }
        }
        OptionRow(stringResource(R.string.slides_equation_display), selected = equations.display) {
            equations.setOwnLine(!equations.display)
        }
        SheetActionRow(KernIcons.Check, stringResource(R.string.slides_equation_done), { if (equations.keep()) onDismiss() })
    }
}

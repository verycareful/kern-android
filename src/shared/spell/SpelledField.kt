// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import dev.kern.shared.theme.KernTheme

/**
 * A plain text field whose unknown words are underlined; the one under the caret is [session]'s picked word, for a
 * [SpellBar] to act on.
 */
@Composable
fun SpelledField(
    session: SpellSession,
    text: String,
    onText: (String) -> Unit,
    textStyle: TextStyle,
    cursorBrush: Brush,
    modifier: Modifier = Modifier,
) {
    var held by remember { mutableStateOf(TextFieldValue(text)) }
    // The text given is the truth: after a replacement the field takes it.
    val value = if (held.text == text) held else held.copy(text = text)
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val marks = rememberMarks(session, text)
    PickAtCaret(session, marks, focused, value.selection)
    BasicTextField(
        value = value,
        onValueChange = {
            held = it
            if (it.text != text) onText(it.text)
        },
        textStyle = textStyle,
        cursorBrush = cursorBrush,
        onTextLayout = { layout = it },
        modifier = modifier
            .underlined(marks, { layout }, KernTheme.colors.danger)
            .onFocusChanged { focused = it.isFocused },
    )
}

/** [text] with [with] where [word] stands, or as it was when the word is no longer there. */
fun replaced(text: String, word: Misspelt, with: String): String =
    if (word.standsIn(text)) text.replaceRange(word.from, word.to, with) else text

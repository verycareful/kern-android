// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Over the tools while the caret stands in a marked word: what it may have been, or keeping it. */
@Composable
fun SpellBar(session: SpellSession, word: Misspelt, onReplace: (Misspelt, String) -> Unit) {
    val colors = KernTheme.colors
    val suggestions by produceState(emptyList<String>(), word.word) {
        value = withContext(Dispatchers.Default) { session.spelling.suggest(word.word) }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun choice(label: String, strong: Boolean, onClick: () -> Unit) = Text(
            label,
            style = KernType.body,
            color = if (strong) colors.text else colors.accent,
            modifier = Modifier
                .clickable(onClick = onClick)
                .heightIn(min = 44.dp)
                .wrapContentHeight()
                .padding(horizontal = 12.dp),
        )
        suggestions.forEach { suggestion ->
            choice(suggestion, strong = true) {
                session.dismiss()
                onReplace(word, suggestion)
            }
        }
        choice(stringResource(R.string.spell_add, word.word), strong = false) { session.add(word.word) }
        choice(stringResource(R.string.spell_ignore), strong = false) { session.ignore(word.word) }
    }
}

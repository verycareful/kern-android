// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The text being checked; null where none is, as in code. */
data class Checked(val text: CharSequence, val markdown: Boolean = false)

/**
 * The spelling of one open text: it is checked a moment after typing pauses, off the main thread, and a word can be
 * ignored until the file is closed.
 */
class SpellSession(
    val spelling: Spelling,
    scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    text: () -> Checked?,
) {
    var marks by mutableStateOf<List<Misspelt>>(emptyList())
        private set

    private var ignored by mutableStateOf(emptySet<String>())

    /** The word the caret stands in, when it is one of [marks]. */
    var picked by mutableStateOf<Misspelt?>(null)
        private set

    init {
        scope.launch {
            snapshotFlow { Triple(text(), spelling.revision, ignored) }.collectLatest { (checked, _, skip) ->
                if (checked == null) {
                    marks = emptyList()
                    picked = null
                    return@collectLatest
                }
                delay(PAUSE_MS)
                marks = withContext(dispatcher) { spelling.check(checked.text.toString(), markdown = checked.markdown) }
                    .filter { it.word !in skip }
                picked = picked?.takeIf { it in marks }
            }
        }
    }

    /** The caret moved to [from] to [to]: a marked word it stands in is picked. */
    fun caret(from: Int, to: Int) {
        picked = marks.firstOrNull { from >= it.from && to <= it.to }
    }

    fun ignore(word: String) {
        ignored = ignored + word
        picked = null
    }

    fun add(word: String) {
        spelling.add(word)
        picked = null
    }

    fun dismiss() {
        picked = null
    }

    private companion object {
        const val PAUSE_MS = 400L
    }
}

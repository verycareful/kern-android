// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The marked words of one field of an editor that has many, such as a paragraph: checked a moment after it changes,
 * off the main thread. [language] is what the file names, or null for the one in Settings.
 */
@Composable
fun rememberMarks(session: SpellSession, text: String, language: String? = null): List<Misspelt> {
    val spelling = session.spelling
    val marks by produceState(emptyList<Misspelt>(), text, language, spelling.revision, session.ignored) {
        delay(SpellSession.PAUSE_MS)
        val found = withContext(Dispatchers.Default) {
            spelling.check(text, language?.takeIf { it.isNotBlank() } ?: spelling.language)
        }
        value = found.filter { it.word !in session.ignored }
    }
    return marks.filter { it.standsIn(text) }
}

/** Tells [session] where the caret is in a focused field, so that a marked word under it is picked. */
@Composable
fun PickAtCaret(session: SpellSession, marks: List<Misspelt>, focused: Boolean, selection: TextRange) {
    LaunchedEffect(focused, selection, marks) {
        if (focused) session.caretIn(marks, selection.min, selection.max)
    }
}

/** Draws a line under each of [marks] of the text that [layout] laid out. */
fun Modifier.underlined(marks: List<Misspelt>, layout: () -> TextLayoutResult?, color: Color): Modifier = drawWithContent {
    drawContent()
    val laid = layout() ?: return@drawWithContent
    for (mark in marks) {
        if (mark.to > laid.layoutInput.text.length) continue
        // A word broken over lines is underlined on each.
        for (line in laid.getLineForOffset(mark.from)..laid.getLineForOffset(mark.to - 1)) {
            val from = maxOf(mark.from, laid.getLineStart(line))
            val to = minOf(mark.to, laid.getLineEnd(line))
            if (from >= to) continue
            val first = laid.getBoundingBox(from)
            val last = laid.getBoundingBox(to - 1)
            val y = first.bottom - MARK_LIFT.toPx()
            drawLine(color, Offset(minOf(first.left, last.left), y), Offset(maxOf(first.right, last.right), y), MARK_WIDTH.toPx())
        }
    }
}

private val MARK_WIDTH = 1.5.dp
private val MARK_LIFT = 2.dp

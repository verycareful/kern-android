// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.DiagramData
import dev.kern.slidesbridge.DiagramGallery
import dev.kern.slidesbridge.DiagramItem
import dev.kern.slidesbridge.DiagramOp
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException

/** One row of the text pane: the item and how deep it stands. */
data class DiagramRow(val item: DiagramItem, val depth: Int)

/** The text pane and menus of the selected SmartArt. What they show is read from the engine after every change. */
class SlideDiagrams internal constructor(
    private val deck: () -> SlidesDeck?,
    private val slide: () -> Int?,
    private val shape: () -> Int?,
    private val change: (List<SlideEdit>) -> Boolean,
    private val report: (SlidesException) -> Unit,
) {
    /** The item whose text is in the field. */
    var picked by mutableStateOf<String?>(null)
        private set
    var text by mutableStateOf("")

    private var revision by mutableIntStateOf(0)

    fun changed() {
        revision++
    }

    fun gallery(): DiagramGallery? = ask { gallery -> gallery.diagramGallery() }

    fun data(): DiagramData? {
        revision
        val shown = slide() ?: return null
        val selected = shape() ?: return null
        return ask { it.diagram(shown, selected) }
    }

    fun rows(data: DiagramData): List<DiagramRow> {
        fun walk(items: List<DiagramItem>, depth: Int): List<DiagramRow> =
            items.flatMap { listOf(DiagramRow(it, depth)) + walk(it.children, depth + 1) }
        return walk(data.items, 0)
    }

    fun pick(item: DiagramItem) {
        picked = item.id
        text = item.text
    }

    fun apply(op: DiagramOp): Boolean {
        val shown = slide() ?: return false
        val selected = shape() ?: return false
        val done = change(listOf(SlideEdit.Diagram(shown, selected, op)))
        if (done && op is DiagramOp.Remove) picked = null
        return done
    }

    private fun <T> ask(question: (SlidesDeck) -> T): T? {
        val open = deck() ?: return null
        return try {
            question(open)
        } catch (e: SlidesException) {
            report(e)
            null
        }
    }
}

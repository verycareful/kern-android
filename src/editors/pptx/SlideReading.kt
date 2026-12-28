// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.ObjectEntry
import dev.kern.slidesbridge.SlideLayers
import dev.kern.slidesbridge.SlidesDeck

/** One object of a slide as a screen reader hears it: a slide is drawn as pictures, which say nothing by themselves. */
internal data class SpokenObject(val layer: LayerInfo, val words: String)

/**
 * The words for each of [layers], in drawing order, which is PowerPoint's reading order: the object's description, then
 * its text, and its name when it has neither. An object of a layout or master is decoration, heard only where someone
 * described it. [text] answers the paragraphs of one entry of [entries].
 */
internal fun spokenObjects(
    layers: List<LayerInfo>,
    entries: List<ObjectEntry>,
    text: (ObjectEntry) -> List<String>,
): List<SpokenObject> {
    val byShape = entries.associateBy { it.shape }
    val members = entries.filter { it.group != null }.groupBy { it.group }
    // A group is one layer, so it speaks for everything inside it, groups within it included.
    fun paragraphs(entry: ObjectEntry): List<String> = text(entry) + members[entry.shape].orEmpty().flatMap(::paragraphs)

    return layers.mapNotNull { layer ->
        val own = layer.origin == LayerOrigin.SLIDE
        val written = byShape[layer.shape]?.takeIf { own }?.let(::paragraphs).orEmpty()
        val words = (listOf(layer.alt) + written).filter { it.isNotBlank() }.joinToString(SPOKEN_PAUSE)
            .ifEmpty { if (own) layer.name else "" }
        SpokenObject(layer, words).takeIf { words.isNotBlank() }
    }
}

/** The [slide]'s objects as they are heard. */
internal fun SlidesDeck.spokenObjects(slide: Int, content: SlideLayers): List<SpokenObject> =
    spokenObjects(content.layers, objects(slide)) { paragraphsOf(slide, it) }

/** What stands between two things said one after the other, so a screen reader pauses there. */
internal const val SPOKEN_PAUSE = ". "

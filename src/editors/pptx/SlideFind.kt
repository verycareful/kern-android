// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.shared.find.FindMessages
import dev.kern.shared.find.FindSearch
import dev.kern.shared.find.FindState
import dev.kern.shared.find.FindTarget
import dev.kern.shared.find.SegmentMatch
import dev.kern.shared.find.TextFinder
import dev.kern.shared.find.TextMatch
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.ObjectEntry
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.Target
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A paragraph of a text body somewhere in the deck. */
data class TextSpot(val target: Target, val paragraph: Int)

/** Every paragraph of the slides' own text: shapes, grouped shapes and table cells, slide by slide. */
internal fun SlidesDeck.textOf(slides: List<Int>): List<Pair<TextSpot, String>> = buildList {
    for (slide in slides) {
        for (entry in objects(slide)) {
            for ((target, paragraphs) in bodiesOf(slide, entry)) {
                paragraphs.forEachIndexed { index, text -> if (text.isNotEmpty()) add(TextSpot(target, index) to text) }
            }
        }
    }
}

/** The text bodies of one object, each with its paragraphs: a shape's own, or a table's cells in rows. */
private fun SlidesDeck.bodiesOf(slide: Int, entry: ObjectEntry): List<Pair<Target, List<String>>> {
    val targets = when (entry.kind) {
        "shape" -> listOf(Target(slide, entry.shape))
        "frame" -> details(slide, entry.shape).table?.let { table ->
            (0 until table.rows).flatMap { row -> (0 until table.columns).map { Target(slide, entry.shape, row to it) } }
        }.orEmpty()
        else -> emptyList()
    }
    return targets.mapNotNull { target ->
        try {
            target to paragraphs(target)
        } catch (e: SlidesException) {
            // A shape without text of its own, or a cell merged into another, holds no body.
            null
        }
    }
}

/** Every paragraph of one object. */
internal fun SlidesDeck.paragraphsOf(slide: Int, entry: ObjectEntry): List<String> = bodiesOf(slide, entry).flatMap { it.second }

/** Find and replace over the whole deck, as PowerPoint searches the slides. */
class SlideFind internal constructor(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val deck: () -> SlidesDeck?,
    private val slides: () -> List<Int>,
    private val readOnly: () -> Boolean,
    private val change: (List<SlideEdit>, String) -> Changes?,
    private val report: (SlidesException) -> Unit,
) : FindTarget {

    override val find = FindState()

    private var text by mutableStateOf<List<Pair<TextSpot, String>>>(emptyList())
    private var reading: Job? = null

    private val search = FindSearch(scope, find, groupOf = { spot: TextSpot -> spot.target.slide }) { text.asSequence() }

    val matches: List<SegmentMatch<TextSpot>> get() = search.matches

    /** Whether [matches] answer the query over the text read, for tests waiting on a search. */
    internal fun isUpToDate(): Boolean = reading?.isActive != true && search.isUpToDate()
    override val matchCount: Int get() = matches.size
    override val matchesCapped: Boolean get() = search.capped
    override val canReplace: Boolean get() = !readOnly()

    val currentMatch: SegmentMatch<TextSpot>? get() = matches.getOrNull(find.currentIn(matches.size))

    /** Reads the deck's text again, while the bar is open. */
    fun read() {
        if (!find.isOpen) return
        val open = deck() ?: return
        val ids = slides()
        reading?.cancel()
        reading = scope.launch {
            try {
                text = withContext(io) { open.textOf(ids) }
            } catch (e: SlidesException) {
                report(e)
            }
        }
    }

    private fun edit(spot: TextSpot, match: TextMatch, with: String) =
        SlideEdit.ReplaceText(spot.target, Position(spot.paragraph, match.start), Position(spot.paragraph, match.end), with)

    /** What [match] in [line] becomes: the replacement, with any groups of a regular expression filled in. */
    private fun TextFinder.expanded(line: String, match: TextMatch): Result<String> =
        replaceAt(line, match, find.replacement).map { it.substring(match.start, it.length - (line.length - match.end)) }

    override fun replaceCurrent() {
        val finder = find.finder ?: return
        val current = currentMatch ?: return
        val line = text.firstOrNull { it.first == current.key }?.second ?: return
        finder.expanded(line, current.match)
            .onSuccess {
                if (change(listOf(edit(current.key, current.match, it)), REPLACE) != null) {
                    find.message = null
                    find.reveal()
                }
            }
            .onFailure { find.message = FindMessages.failed(it) }
    }

    /** Replaces every match on every slide as one step of undo; nothing changes if any replacement fails. */
    override fun replaceAll() {
        val finder = find.finder ?: return
        val edits = runCatching {
            text.flatMap { (spot, line) ->
                // Last first, so each place before it still stands where it was found.
                finder.findAll(line).asReversed().map { edit(spot, it, finder.expanded(line, it).getOrThrow()) }
            }
        }.getOrElse {
            find.message = FindMessages.failed(it)
            return
        }
        if (edits.isEmpty() || change(edits, REPLACE) != null) find.message = FindMessages.replaced(edits.size, find.deletes)
    }

    private companion object {
        /** The name of the undo step. */
        const val REPLACE = "replace"
    }
}

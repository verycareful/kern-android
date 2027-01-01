// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

/** One caption and the milliseconds of its clip it shows for. */
data class Cue(val from: Long, val to: Long, val text: String)

private val CUE_TIMES = Regex("""^\s*((?:\d+:)?\d\d:\d\d\.\d{3})\s+-->\s+((?:\d+:)?\d\d:\d\d\.\d{3})""")
private val CUE_TAG = Regex("<[^>]*>")
private val ENTITIES = listOf("&lt;" to "<", "&gt;" to ">", "&nbsp;" to "\u00a0", "&lrm;" to "\u200e", "&rlm;" to "\u200f", "&amp;" to "&")

/**
 * The cues of a WebVTT file, W3C WebVTT section 4: blocks apart by a blank line, a timing line, then the text. Styling
 * tags and cue settings are dropped; notes, styles and regions have no timing line and are passed over.
 */
internal fun parseWebVtt(file: String): List<Cue> =
    file.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n{2,}")).mapNotNull { block ->
        val lines = block.trim('\n').lines()
        val at = lines.indexOfFirst { CUE_TIMES.containsMatchIn(it) }
        if (at < 0) return@mapNotNull null
        val (from, to) = CUE_TIMES.find(lines[at])!!.destructured
        var text = lines.drop(at + 1).joinToString("\n").replace(CUE_TAG, "")
        for ((entity, mark) in ENTITIES) text = text.replace(entity, mark)
        if (text.isEmpty()) null else Cue(millis(from), millis(to), text)
    }

private fun millis(time: String): Long {
    val (clock, thousandths) = time.split('.')
    return clock.split(':').fold(0L) { total, part -> total * 60 + part.toLong() } * 1000 + thousandths.toLong()
}

/** What shows at [position] of the clip, or null between cues. */
internal fun cueAt(cues: List<Cue>, position: Long): String? =
    cues.filter { position >= it.from && position < it.to }.joinToString("\n") { it.text }.ifEmpty { null }

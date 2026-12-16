package dev.kern.shared.find

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job

/**
 * A match inside one segment of a document: a paragraph, a cell, a shape, a chapter
 * block. [key] says which segment; [match] is the range within that segment's text.
 */
data class SegmentMatch<K>(val key: K, val match: TextMatch)

/** Every match across [segments], in the order the segments are given. */
fun <K> TextFinder.findIn(segments: Sequence<Pair<K, CharSequence>>): List<SegmentMatch<K>> =
    segments.flatMap { (key, text) -> findAll(text).asSequence().map { SegmentMatch(key, it) } }.toList()

/** What a capped search found: at most its limit of [matches], and whether [capped] left more out. */
data class FoundMatches<K>(val matches: List<SegmentMatch<K>>, val capped: Boolean)

/**
 * The first [limit] matches across [segments], in order, for a search that a newer one can
 * cancel. The text is read through [CancellableText], so cancelling stops a match that is
 * still running, such as a regex backtracking through a long line.
 */
suspend fun <K> TextFinder.findIn(segments: List<Pair<K, CharSequence>>, limit: Int): FoundMatches<K> {
    val job = currentCoroutineContext().job
    val out = ArrayList<SegmentMatch<K>>()
    for ((key, text) in segments) {
        job.ensureActive()
        // One more than still fits, so a full list can tell whether anything was left out.
        for (match in findAll(CancellableText(text, job), limit - out.size + 1)) {
            if (out.size == limit) return FoundMatches(out, capped = true)
            out += SegmentMatch(key, match)
        }
    }
    return FoundMatches(out, capped = false)
}

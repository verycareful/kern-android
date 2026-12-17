package dev.kern.shared.find

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The find bar's matches in one editor, searched off the main thread.
 *
 * While the bar is open with a usable query, [segments] is read inside a snapshot on a
 * background thread, and read again whenever state it read changes, so the text it lists
 * is a consistent copy that the main thread can keep editing. A new query waits
 * [DEBOUNCE_MS] for typing to pause and drops the old query's matches at once. An edit to
 * the text searches again straight away and keeps the matches it had until the new ones
 * are in, so Replace can be pressed again without waiting. Either way a newer change
 * cancels the search still running, even one deep in a slow regex.
 *
 * At most [LIMIT] matches are kept. [inGroup] hands each paragraph, block or cell its own
 * matches, grouped once per search by [groupOf], so drawing an item never walks the whole list.
 *
 * When the matches for a request land, the current match is revealed again if the query
 * is new or [FindState.reveal] was asked for since the last search, as a replace does;
 * plain typing in the document never scrolls back to a match.
 */
class FindSearch<K, G>(
    scope: CoroutineScope,
    private val find: FindState,
    private val groupOf: (K) -> G,
    private val segments: () -> Sequence<Pair<K, CharSequence>>,
) {
    private var found by mutableStateOf(Found<K, G>(null, emptyList(), emptyList(), capped = false, emptyMap()))

    val matches: List<SegmentMatch<K>> get() = found.matches

    /** True when the search stopped at [LIMIT] matches with more left in the text. */
    val capped: Boolean get() = found.capped

    /** The matches whose key [groupOf] puts in [group], in document order. */
    fun inGroup(group: G): List<SegmentMatch<K>> = found.groups[group].orEmpty()

    /** True when any match falls in [group]. */
    fun hasGroup(group: G): Boolean = group in found.groups

    /** The [FindState.revision] already answered with the matches it asked for. */
    private var settledRevision = find.revision

    init {
        // Dispatched rather than started at once, so [segments] is first read after the
        // editor that owns this search has finished constructing.
        scope.launch(Dispatchers.Main) {
            snapshotFlow {
                val finder = find.activeFinder
                Request(finder, if (finder == null) emptyList() else segments().toList(), find.revision)
            }
                .flowOn(Dispatchers.Default)
                .collectLatest(::answer)
        }
    }

    private suspend fun answer(request: Request<K>) {
        val finder = request.finder
        if (finder == null) {
            found = Found(null, emptyList(), emptyList(), capped = false, emptyMap())
            settledRevision = request.revision
            clearSearchingNote()
            return
        }
        val newQuery = finder !== found.finder
        val sameText = !newQuery && withContext(Dispatchers.Default) { sameSegments(request.segments, found.segments) }
        if (sameText) {
            // Only the current match moved; the matches already answer this text.
            settledRevision = request.revision
            return
        }
        val reveal = newQuery || request.revision != settledRevision
        if (newQuery) found = Found(finder, emptyList(), emptyList(), capped = false, emptyMap())
        coroutineScope {
            val note = launch {
                delay((if (newQuery) DEBOUNCE_MS else 0L) + SEARCHING_NOTE_AFTER_MS)
                // A note already in the bar, such as what a replace all did, stays.
                if (find.message == null) find.message = FindMessages.searching
            }
            found = withContext(Dispatchers.Default) {
                if (newQuery) delay(DEBOUNCE_MS)
                val result = finder.findIn(request.segments, LIMIT)
                Found(finder, request.segments, result.matches, result.capped, result.matches.groupBy { groupOf(it.key) })
            }
            note.cancel()
        }
        clearSearchingNote()
        if (reveal) find.reveal()
        settledRevision = find.revision
    }

    private fun clearSearchingNote() {
        if (find.message == FindMessages.searching) find.message = null
    }

    /**
     * True when [matches] answer the current query and text. Reads the text on the calling
     * thread, so it is for tests waiting on a search, not for drawing.
     */
    internal fun isUpToDate(): Boolean {
        val finder = find.activeFinder
        val current = found
        if (finder == null) return current.finder == null && current.matches.isEmpty()
        return finder === current.finder && settledRevision == find.revision &&
            sameSegments(segments().toList(), current.segments)
    }

    /** What one search answered: the [finder] and the [segments] it searched. */
    private class Found<K, G>(
        val finder: TextFinder?,
        val segments: List<Pair<K, CharSequence>>,
        val matches: List<SegmentMatch<K>>,
        val capped: Boolean,
        val groups: Map<G, List<SegmentMatch<K>>>,
    )

    /** One reading of the editor; identity equality, so every reading is answered. */
    private class Request<K>(val finder: TextFinder?, val segments: List<Pair<K, CharSequence>>, val revision: Int)

    companion object {
        /** How long a new query waits for typing to pause before it searches. */
        const val DEBOUNCE_MS = 150L

        /** The most matches kept; the bar shows the count as "10000+" when there are more. */
        const val LIMIT = 10_000

        /** How long a search runs before the bar says it is searching. */
        const val SEARCHING_NOTE_AFTER_MS = 250L

        /** True when both list the same keys with the same text objects, which is cheap to check. */
        private fun <K> sameSegments(a: List<Pair<K, CharSequence>>, b: List<Pair<K, CharSequence>>): Boolean {
            if (a.size != b.size) return false
            for (i in a.indices) {
                val (ka, ta) = a[i]
                val (kb, tb) = b[i]
                if (ta !== tb && ta != tb) return false
                if (ka != kb) return false
            }
            return true
        }
    }
}

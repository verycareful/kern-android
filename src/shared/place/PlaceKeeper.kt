// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.place

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The reader's place in the document one editor has open. The editor's view model [open]s it
 * with the document and [close]s it when it goes; the screen goes to the place when it is
 * first shown, or shown again, and [note]s each move from there.
 *
 * A place is kept once the reader has been still for [SETTLE_MS], and when the editor closes.
 * It says nothing about the document's content, so it never marks the document as changed.
 */
class PlaceKeeper(context: Context, private val scope: CoroutineScope) {

    private val store = PlaceStore.of(context)
    private var uri: Uri? = null
    private var place: Map<String, Int> = emptyMap()
    private var saving: Job? = null

    /** Reads the place kept for [uri]. Waits for the disk, so it is called off the main thread. */
    fun open(uri: Uri) {
        place = store.get(uri)
        this.uri = uri
    }

    /** The value noted under [name], or 0. */
    operator fun get(name: String): Int = place[name] ?: 0

    /** The index noted under [name] in a list of [count]: the last one when the list is now shorter. */
    fun index(name: String, count: Int): Int = get(name).coerceIn(0, (count - 1).coerceAtLeast(0))

    /** The reader is now at [values]; what the place says under other names stands. */
    fun note(vararg values: Pair<String, Int>) {
        if (uri == null) return
        val next = place + values
        if (next == place) return
        place = next
        saving?.cancel()
        saving = scope.launch {
            delay(SETTLE_MS)
            save()
        }
    }

    /** Keeps a move that has not settled yet. */
    fun close() {
        if (saving == null) return
        saving?.cancel()
        save()
    }

    private fun save() {
        saving = null
        uri?.let { store.put(it, place) }
    }

    companion object {
        internal const val SETTLE_MS = 500L

        // The names the editors note their places under.
        const val PAGE = "page"
        const val CHAPTER = "chapter"
        const val SLIDE = "slide"
        const val SHEET = "sheet"
        const val ROW = "row"
        const val COLUMN = "column"
        /** An item of a list, and how far into it the screen starts, in [PARTS]ths of its height. */
        const val ITEM = "item"
        const val PART = "part"
        /** Offsets in a text: the first line on screen, and the caret. */
        const val TOP = "top"
        const val CARET = "caret"
        /** 1 while a Markdown file is in Edit, else 0. */
        const val EDITING = "editing"
        /** How far down a rendered page the screen starts, in [PARTS]ths of the page's height. */
        const val PREVIEW = "preview"

        /** The parts a height is counted in, fine enough for a pixel in a long page. */
        const val PARTS = 1_000_000
    }
}

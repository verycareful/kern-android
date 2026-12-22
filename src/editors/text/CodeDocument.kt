// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.markdownbridge.KernkraftMarkdown.CodeCheck
import dev.kern.markdownbridge.KernkraftMarkdown.CodeSpan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * kernkraft's calls on an open code file, by handle. A call that is refused answers null (or a
 * failed check), and the file is then to be opened again.
 */
internal interface CodeEngine {
    fun open(language: String, text: String): Long?

    /** Replaces chars [from] to [to] of the text at [revision] and gives the new revision. */
    fun edit(handle: Long, revision: Long, from: Int, to: Int, text: String): Long?
    fun highlight(handle: Long, revision: Long, from: Int, to: Int): List<CodeSpan>?
    fun check(handle: Long, revision: Long): CodeCheck
    fun close(handle: Long)
}

internal object KernkraftCodeEngine : CodeEngine {
    override fun open(language: String, text: String) = KernkraftMarkdown.codeOpen(language, text)
    override fun edit(handle: Long, revision: Long, from: Int, to: Int, text: String) =
        KernkraftMarkdown.codeEdit(handle, revision, from, to, text)
    override fun highlight(handle: Long, revision: Long, from: Int, to: Int) =
        KernkraftMarkdown.codeHighlight(handle, revision, from, to)
    override fun check(handle: Long, revision: Long) = KernkraftMarkdown.codeCheck(handle, revision)
    override fun close(handle: Long) = KernkraftMarkdown.codeClose(handle)
}

/**
 * A code file kernkraft keeps open while it is edited, so a question costs what changed and what
 * is asked for, not the whole text. Each question brings the text it is about: what differs from
 * the text kernkraft has is sent first. Questions run off the main thread, one at a time.
 */
internal class CodeDocument(private val language: String, private val engine: CodeEngine) {

    private class Open(val handle: Long, val revision: Long, val text: String)

    private val lock = Mutex()
    private var open: Open? = null
    private var closed = false

    /** The colours of chars [from] to [to] of [text]; none when kernkraft cannot give them. */
    suspend fun highlight(text: String, from: Int, to: Int): List<CodeSpan> = ask(text) {
        engine.highlight(it.handle, it.revision, from.coerceIn(0, text.length), to.coerceIn(0, text.length))
    }.orEmpty()

    /** The syntax errors of [text]. */
    suspend fun check(text: String): CodeCheck =
        ask(text) { opened -> engine.check(opened.handle, opened.revision).takeIf { it is CodeCheck.Ok } } ?: CodeCheck.EngineMissing

    /** Closes the file in kernkraft once a question still running has ended; later questions get no answer. */
    fun close() {
        CoroutineScope(Dispatchers.Default).launch {
            lock.withLock {
                closed = true
                drop()
            }
        }
    }

    private suspend fun <T : Any> ask(text: String, question: (Open) -> T?): T? = withContext(Dispatchers.Default) {
        lock.withLock {
            if (closed) return@withLock null
            val had = open != null
            bringTo(text)?.let(question)?.let { return@withLock it }
            // Refused on a file that was open already: what kernkraft holds is not to be relied on.
            if (!had) return@withLock null
            drop()
            bringTo(text)?.let(question)
        }
    }

    /** The open file with [text] in it, changed or opened as needed; null when kernkraft refuses. */
    private fun bringTo(text: String): Open? {
        val current = open
        if (current == null) {
            open = engine.open(language, text)?.let { Open(it, FIRST_REVISION, text) }
            return open
        }
        val change = changeBetween(current.text, text) ?: return current
        val revision = engine.edit(current.handle, current.revision, change.from, change.to, change.text) ?: return null
        return Open(current.handle, revision, text).also { open = it }
    }

    private fun drop() {
        open?.let { engine.close(it.handle) }
        open = null
    }

    /** Chars [from] to [to] of a text, replaced by [text]. */
    internal data class Change(val from: Int, val to: Int, val text: String)

    internal companion object {
        private const val FIRST_REVISION = 0L

        /**
         * The one change that turns [old] into [new], or null when they are the same. It never
         * starts or ends between the two chars of a surrogate pair, which kernkraft refuses.
         */
        fun changeBetween(old: String, new: String): Change? {
            var (start, oldEnd, newEnd) = SourceText.changed(old, new) ?: return null
            if (start > 0 && old[start - 1].isHighSurrogate()) start--
            if (oldEnd < old.length && old[oldEnd].isLowSurrogate()) {
                oldEnd++
                newEnd++
            }
            return Change(start, oldEnd, new.substring(start, newEnd))
        }
    }
}

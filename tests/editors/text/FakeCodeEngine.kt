// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import dev.kern.markdownbridge.KernkraftMarkdown.CodeCheck
import dev.kern.markdownbridge.KernkraftMarkdown.CodeError
import dev.kern.markdownbridge.KernkraftMarkdown.CodeSpan
import java.util.concurrent.CopyOnWriteArrayList

/** Holds open files as kernkraft does, and refuses what it refuses: another revision, a change that does not fit. */
internal class FakeCodeEngine(
    private val colours: (text: String, from: Int, to: Int) -> List<CodeSpan> = { _, _, _ -> emptyList() },
    private val errors: (text: String) -> List<CodeError> = { emptyList() },
    private val complete: Boolean = true,
) : CodeEngine {

    private class File(var text: String, var revision: Long = 0)

    private val files = HashMap<Long, File>()
    private var last = 0L

    var opened = 0
        private set
    val asked = CopyOnWriteArrayList<Pair<Int, Int>>()
    val openFiles: Int @Synchronized get() = files.size

    /** The text of the one open file. */
    val text: String @Synchronized get() = files.values.single().text

    /** Loses every open file, as a process that was restarted would. */
    @Synchronized
    fun forget() = files.clear()

    @Synchronized
    override fun open(language: String, text: String): Long {
        opened++
        files[++last] = File(text)
        return last
    }

    @Synchronized
    override fun edit(handle: Long, revision: Long, from: Int, to: Int, text: String): Long? {
        val file = at(handle, revision) ?: return null
        if (cutsAPair(file.text, from) || cutsAPair(file.text, to)) return null
        file.text = file.text.replaceRange(from, to, text)
        return ++file.revision
    }

    @Synchronized
    override fun highlight(handle: Long, revision: Long, from: Int, to: Int): List<CodeSpan>? {
        val file = at(handle, revision) ?: return null
        asked += from to to
        return colours(file.text, from, to)
    }

    @Synchronized
    override fun check(handle: Long, revision: Long): CodeCheck {
        val file = at(handle, revision) ?: return CodeCheck.Failed("UnknownHandle", "refused")
        return CodeCheck.Ok(errors(file.text), complete)
    }

    @Synchronized
    override fun close(handle: Long) {
        files.remove(handle)
    }

    private fun at(handle: Long, revision: Long): File? = files[handle]?.takeIf { it.revision == revision }

    private fun cutsAPair(text: String, at: Int) = at in 1 until text.length && text[at - 1].isHighSurrogate() && text[at].isLowSurrogate()
}

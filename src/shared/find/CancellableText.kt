package dev.kern.shared.find

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/**
 * [text] for a search that [job] may cancel. Every [CHECK_EVERY] characters read, it
 * throws [CancellationException] once [job] is no longer active, so a regex that would
 * backtrack for minutes stops as soon as the search is not wanted.
 */
internal class CancellableText(private val text: CharSequence, private val job: Job) : CharSequence {
    private var reads = 0

    override val length: Int get() = text.length

    override fun get(index: Int): Char {
        if (++reads % CHECK_EVERY == 0 && !job.isActive) throw CancellationException()
        return text[index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        CancellableText(text.subSequence(startIndex, endIndex), job)

    override fun toString(): String = text.toString()

    private companion object {
        const val CHECK_EVERY = 1024
    }
}

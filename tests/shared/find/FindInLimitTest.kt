package dev.kern.shared.find

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The capped, cancellable search across segments that the find bar runs off the main thread. */
class FindInLimitTest {

    private fun finder(query: String, regex: Boolean = false): TextFinder =
        (FindQuery.compile(query, FindOptions(regex = regex)) as FindQuery.Ready).finder

    private val segments = listOf(0 to "cat cat", 1 to "dog", 2 to "cat")

    @Test
    fun underTheLimit_keepsEveryMatchInOrder() = runBlocking {
        val found = finder("cat").findIn(segments, limit = 10)
        assertEquals(listOf(0, 0, 2), found.matches.map { it.key })
        assertFalse(found.capped)
    }

    @Test
    fun exactlyTheLimit_isNotCapped() = runBlocking {
        val found = finder("cat").findIn(segments, limit = 3)
        assertEquals(3, found.matches.size)
        assertFalse(found.capped)
    }

    @Test
    fun overTheLimit_keepsTheFirstAndSaysMoreWereLeft() = runBlocking {
        val inOneSegment = finder("cat").findIn(segments, limit = 1)
        assertEquals(listOf(SegmentMatch(0, TextMatch(0, 3))), inOneSegment.matches)
        assertTrue(inOneSegment.capped)
        val acrossSegments = finder("cat").findIn(segments, limit = 2)
        assertEquals(listOf(0, 0), acrossSegments.matches.map { it.key })
        assertTrue(acrossSegments.capped)
    }

    @Test
    fun cancelling_stopsARegexThatBacktracksForever() = runBlocking {
        // With no b to find, (.*a){20}b tries every way to cut 60 a into 20 pieces.
        val runaway = async(Dispatchers.Default) { finder(RUNAWAY, regex = true).findIn(listOf(0 to "a".repeat(60)), limit = 10) }
        delay(RUN_BEFORE_CANCEL_MS)
        runaway.cancel()
        withTimeout(STOP_WITHIN_MS) { runaway.join() }
        assertTrue(runaway.isCancelled)
    }

    @Test
    fun cancellableText_readsLikeItsText() {
        val text = CancellableText("hello", Job())
        assertEquals(5, text.length)
        assertEquals('e', text[1])
        assertEquals("ell", text.subSequence(1, 4).toString())
        assertEquals("hello", text.toString())
    }

    @Test(expected = CancellationException::class)
    fun cancellableText_throwsOnceItsJobIsCancelled() {
        val text = CancellableText("a".repeat(CHARS_PAST_A_CHECK), Job().apply { cancel() })
        for (i in text.indices) text[i]
    }

    private companion object {
        const val RUNAWAY = "(.*a){20}b"
        const val RUN_BEFORE_CANCEL_MS = 100L
        const val STOP_WITHIN_MS = 2_000L
        const val CHARS_PAST_A_CHECK = 4096
    }
}

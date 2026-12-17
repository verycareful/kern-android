package dev.kern.shared.find

import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import dev.kern.R
import dev.kern.i18n.uiText

/** The find bar's background search: when it searches, what it keeps meanwhile, and when it reveals. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FindSearchTest {

    private val scope = CoroutineScope(SupervisorJob())
    private val find = FindState()
    private val paragraphs = mutableStateListOf("a cat", "no", "cat and cat")

    /** Groups by whether the paragraph is even, to show that a group gathers several keys. */
    private val search = FindSearch(scope, find, groupOf = { i: Int -> i % 2 == 0 }) {
        paragraphs.asSequence().mapIndexed { i, text -> i to text }
    }

    @After
    fun stop() = scope.cancel()

    private fun open(query: String) {
        find.open()
        find.query = query
        search.settle()
    }

    /** Runs the main looper until [done], announcing snapshot changes as a frame would. */
    private fun until(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    @Test
    fun aClosedBar_searchesNothing() {
        find.query = "cat"
        search.settle()
        assertTrue(search.matches.isEmpty())
    }

    @Test
    fun matches_arriveInOrderAndByGroup() {
        open("cat")
        assertEquals(listOf(0, 2, 2), search.matches.map { it.key })
        assertEquals(listOf(0, 2, 2), search.inGroup(true).map { it.key })
        assertTrue(search.inGroup(false).isEmpty())
        assertTrue(search.hasGroup(true))
        assertFalse(search.hasGroup(false))
        assertFalse(search.capped)
    }

    @Test
    fun aNewQuery_dropsTheOldMatchesAtOnce() {
        open("cat")
        find.query = "and"
        until { search.matches.isEmpty() }
        search.settle()
        assertEquals(listOf(2), search.matches.map { it.key })
    }

    @Test
    fun anEdit_keepsTheMatchesUntilTheNewOnesAreIn() {
        open("cat")
        paragraphs[1] = "cat"
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, search.matches.size)
        search.settle()
        assertEquals(listOf(0, 1, 2, 2), search.matches.map { it.key })
    }

    @Test
    fun closingTheBar_clearsTheMatches() {
        open("cat")
        find.close()
        search.settle()
        assertTrue(search.matches.isEmpty())
    }

    @Test
    fun moreThanTheLimit_isCapped() {
        paragraphs.add("a".repeat(FindSearch.LIMIT + 1))
        open("a")
        assertEquals(FindSearch.LIMIT, search.matches.size)
        assertTrue(search.capped)
    }

    @Test
    fun results_revealForANewQueryOrAReplaceButNotForTyping() {
        open("cat")
        val afterQuery = find.revision
        paragraphs[1] = "typed"
        search.settle()
        assertEquals(afterQuery, find.revision)

        paragraphs[0] = "a dog"
        find.reveal()
        val asked = find.revision
        search.settle()
        assertTrue(find.revision > asked)
    }

    @Test
    fun aRunawayRegex_saysItIsSearchingAndGivesWayToTheNextQuery() {
        paragraphs.add("a".repeat(RUNAWAY_LENGTH))
        find.open()
        find.regex = true
        find.query = RUNAWAY
        until {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CLOCK_STEP_MS))
            find.message == FindMessages.searching
        }
        find.query = "no"
        search.settle()
        assertEquals(listOf(1), search.matches.map { it.key })
        assertEquals(null, find.message)
    }

    @Test
    fun aSlowSearchAfterAReplaceAll_leavesItsNoteInTheBar() {
        find.open()
        find.regex = true
        find.query = RUNAWAY
        search.settle()
        val note = FindMessage(uiText(R.string.find_formula_not_replaced), isError = true)
        // A replace all edits the text and then says what it did; the new text takes long to search.
        paragraphs.add("a".repeat(RUNAWAY_LENGTH))
        find.message = note
        repeat(NOTE_STEPS) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CLOCK_STEP_MS))
            Thread.sleep(POLL_MS)
        }
        assertEquals(note, find.message)
        paragraphs.removeAt(paragraphs.lastIndex)
        search.settle()
        assertEquals(note, find.message)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
        /** With no b to find, this tries every way to cut [RUNAWAY_LENGTH] a into 20 pieces. */
        const val RUNAWAY = "(.*a){20}b"
        const val RUNAWAY_LENGTH = 60
        const val CLOCK_STEP_MS = 50L
        /** Enough steps of the clock to pass the time after which a search says it is searching. */
        const val NOTE_STEPS = 40
    }
}

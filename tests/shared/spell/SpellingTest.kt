// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A checker whose one rule is that "teh" is wrong. */
internal class FakeSpellEngine : SpellEngine {
    var words = emptySet<String>()
    var picked = emptyList<File>()

    override fun check(text: String, language: String, markdown: Boolean): List<Misspelt> =
        Regex("teh\\w*").findAll(text).filter { it.value !in words }
            .map { Misspelt(it.range.first, it.range.last + 1, it.value) }.toList()

    override fun suggest(word: String, language: String) = listOf("the")

    override fun setWords(words: Collection<String>) {
        this.words = words.toSet()
    }

    override fun setDictionaries(files: List<File>) {
        picked = files
    }

    override fun languages() = listOf("en-GB", "en-US")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpellingTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val engine = FakeSpellEngine()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("spelling-test", 0)

    private fun spelling(folder: File = File(temp.root, "dictionaries")) = Spelling(engine, prefs, folder) { true }

    @After
    fun stop() {
        scope.cancel()
        prefs.edit().clear().commit()
    }

    private fun waitFor(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out" }
            Snapshot.sendApplyNotifications()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun the_switch_stops_all_marks_and_is_kept() {
        val spelling = spelling()
        assertEquals(1, spelling.check("teh cat").size)
        spelling.updateEnabled(false)
        assertTrue(spelling.check("teh cat").isEmpty())
        assertFalse(spelling().enabled)
    }

    @Test
    fun an_added_word_is_kept_and_handed_to_the_engine_again() {
        spelling().add("teh")
        assertTrue(spelling().check("teh").isEmpty())
    }

    @Test
    fun a_dictionary_needs_both_files_under_one_name() {
        val spelling = spelling()
        assertFalse(spelling.addDictionary(listOf("hi.dic" to byteArrayOf(1))))
        assertFalse(spelling.addDictionary(listOf("hi.dic" to byteArrayOf(1), "other.aff" to byteArrayOf(2))))
        assertTrue(spelling.addDictionary(listOf("hi.dic" to byteArrayOf(1), "hi.aff" to byteArrayOf(2))))
        assertEquals(listOf("hi.dic"), engine.picked.map { it.name })
    }

    @Test
    fun english_is_british_outside_north_america() {
        assertEquals("en-GB", Spelling.usualLanguage(Locale.forLanguageTag("en-IN")))
        assertEquals("en-US", Spelling.usualLanguage(Locale.US))
        assertEquals("en-US", Spelling.usualLanguage(Locale.FRANCE))
    }

    @Test
    fun a_text_is_marked_after_typing_pauses_and_a_word_can_be_ignored() {
        val text = mutableStateOf("teh cat")
        val session = SpellSession(spelling(), scope, Dispatchers.Unconfined) { Checked(text.value) }
        waitFor { session.marks.size == 1 }
        session.caret(1, 1)
        assertEquals("teh", session.picked?.word)
        session.caret(5, 5)
        assertNull(session.picked)
        session.ignore("teh")
        waitFor { session.marks.isEmpty() }
        assertFalse(Misspelt(0, 3, "teh").standsIn("the cat"))
    }

    @Test
    fun word_marks_follow_runs_with_mixed_styles() {
        // A field holds its styles apart from its text, so a word split between two styles is one word.
        val field = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("a te") }
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("h cat") }
        }
        assertEquals(listOf(Misspelt(2, 5, "teh")), spelling().check(field.text))
    }
}

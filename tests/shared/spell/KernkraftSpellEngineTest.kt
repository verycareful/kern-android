// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import dev.kern.spellbridge.KernkraftSpell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The bridge against the checker itself. Skipped where the library is not on `java.library.path`: build it for this
 * machine with `cargo build -p kernkraft-jni --release` in kernkraft and add its folder to the path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KernkraftSpellEngineTest {

    @Test
    fun the_built_in_english_marks_suggests_and_learns() {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSpell.available)
        val engine = KernkraftSpellEngine()
        assertTrue(engine.languages().containsAll(listOf("en-GB", "en-US")))
        // Places are in Kotlin's code units, past a letter outside the basic plane.
        assertEquals(listOf(Misspelt(3, 7, "helo")), engine.check("\uD83D\uDE00 helo world", "en-GB", false))
        assertTrue("hello" in engine.suggest("helo", "en-GB"))
        engine.setWords(listOf("helo"))
        assertTrue(engine.check("helo", "en-GB", false).isEmpty())
        engine.setWords(emptyList())
        // Code inside Markdown is not checked.
        assertTrue(engine.check("`helo`", "en-GB", true).isEmpty())
        assertEquals("NoDictionary", assertThrows(SpellException::class.java) { engine.check("x", "xx", false) }.kind)
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SECRET = "s3cr3t-pass"

/** Passwords set, asked for and removed by the engine itself. Skipped like [KernkraftDeckEngineTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesPasswordEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun fresh(): File {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new.pptx")
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        return file
    }

    private fun refusal(file: File, password: String?): SlidesException = try {
        KernkraftDeck.open(file.path, password = password).close()
        fail("opened without being refused")
        throw AssertionError()
    } catch (e: SlidesException) {
        e
    }

    @Test
    fun a_password_protects_the_saved_deck_until_it_is_removed() {
        val file = fresh()
        KernkraftDeck.open(file.path).use { deck ->
            assertFalse(deck.opened.protected)
            val now = deck.setPassword(SECRET)
            assertTrue(now.protected)
            assertTrue(now.modified)
            assertTrue(deck.save(null, copy = false, replace = false, accepted = emptyList()).saved)
        }
        assertEquals(EngineNames.PASSWORD_NEEDED, refusal(file, null).kind)
        val wrong = refusal(file, "not-$SECRET")
        assertEquals(EngineNames.WRONG_PASSWORD, wrong.kind)
        assertFalse(wrong.message.orEmpty().contains(SECRET))
        KernkraftDeck.open(file.path, password = SECRET).use { deck ->
            assertTrue(deck.opened.protected)
            assertFalse(deck.setPassword(null).protected)
            assertTrue(deck.save(null, copy = false, replace = false, accepted = emptyList()).saved)
        }
        KernkraftDeck.open(file.path).use { assertFalse(it.opened.protected) }
    }
}

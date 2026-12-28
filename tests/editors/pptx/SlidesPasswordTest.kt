// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.EngineNames
import dev.kern.slidesbridge.SlidesException
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val SECRET = "s3cret"

/** Protected presentations: asked for their password when opened, and given or rid of one in the editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesPasswordTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck
    private val given = mutableListOf<String?>()

    @Before
    fun makeDocument() {
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun model(opener: DeckOpener) =
        SlidesEditorViewModel(app, opener, Dispatchers.Unconfined, Dispatchers.Unconfined)

    /** Opens as the engine opens a deck protected with [SECRET]. */
    private val protectedOpener = DeckOpener { file, password ->
        given += password
        when (password) {
            SECRET -> FakeSlidesDeck(file).also { deck = it }
            null -> throw SlidesException(EngineNames.PASSWORD_NEEDED, "encrypted")
            else -> throw SlidesException(EngineNames.WRONG_PASSWORD, "wrong password")
        }
    }

    private fun SlidesEditorViewModel.opened(): SlidesEditorViewModel {
        start(Uri.fromFile(document).toString())
        idle()
        look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return this
    }

    private fun save(vm: SlidesEditorViewModel): Boolean {
        val result = AtomicReference<Boolean>()
        vm.save { ok, _ -> result.set(ok) }
        idle()
        return result.get()
    }

    @Test
    fun a_protected_deck_asks_for_its_password_and_opens_with_it() {
        val vm = model(protectedOpener).opened()
        val question = vm.passwordQuestion!!
        assertFalse(question.wrong)
        assertNull(vm.opened)
        question.answer(SECRET)
        idle()
        assertNull(vm.passwordQuestion)
        assertNotNull(vm.opened)
        assertNull(vm.error)
        assertFalse(vm.loading)
        assertEquals(listOf(null, SECRET), given)
    }

    @Test
    fun a_wrong_password_is_said_and_asked_again() {
        val vm = model(protectedOpener).opened()
        vm.passwordQuestion!!.answer("guess")
        idle()
        assertTrue(vm.passwordQuestion!!.wrong)
        assertNull(vm.opened)
        vm.passwordQuestion!!.answer(SECRET)
        idle()
        assertNotNull(vm.opened)
    }

    @Test
    fun giving_up_on_the_password_opens_nothing_and_says_why() {
        val vm = model(protectedOpener).opened()
        vm.passwordQuestion!!.answer(null)
        idle()
        assertNull(vm.passwordQuestion)
        assertFalse(vm.loading)
        assertNull(vm.opened)
        assertEquals(app.getString(R.string.slides_password_needed), vm.error!!.asString(app))
        assertEquals("the working copy is removed", 0, File(app.cacheDir, "slides").listFiles().orEmpty().size)
    }

    @Test
    fun encryption_kern_cannot_open_and_a_changed_file_are_said_in_words() {
        val cases = mapOf(
            EngineNames.UNSUPPORTED_ENCRYPTION to R.string.slides_encryption_unsupported,
            EngineNames.ALTERED to R.string.slides_file_altered,
        )
        for ((kind, words) in cases) {
            val vm = model { _, _ -> throw SlidesException(kind, "from the engine") }.opened()
            assertNull(kind, vm.passwordQuestion)
            assertEquals(kind, app.getString(words), vm.error!!.asString(app))
        }
    }

    @Test
    fun a_password_set_is_unsaved_until_the_next_save() {
        val vm = model { file, _ -> FakeSlidesDeck(file).also { deck = it } }.opened()
        assertFalse(vm.protected)
        vm.setPassword(SECRET)
        idle()
        assertEquals(SECRET, deck.password)
        assertTrue(vm.protected)
        assertTrue(vm.dirty)
        assertTrue(save(vm))
        assertFalse(vm.dirty)
    }

    @Test
    fun removing_the_password_marks_the_deck_unsaved() {
        val vm = model(protectedOpener).opened()
        vm.passwordQuestion!!.answer(SECRET)
        idle()
        vm.setPassword(null)
        idle()
        assertNull(deck.password)
        assertFalse(vm.protected)
        assertTrue(vm.dirty)
    }

    @Test
    fun a_deck_opened_protected_says_so() {
        val vm = model { file, _ -> FakeSlidesDeck(file, protected = true).also { deck = it } }.opened()
        assertTrue(vm.protected)
        assertFalse(vm.dirty)
    }
}

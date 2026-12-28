// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.slidesbridge.Box
import java.io.File
import java.util.concurrent.TimeUnit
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

/** Unsaved changes outlive the app being stopped, and go only when saved or given up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlideRecoveryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck
    private var asks = emptyList<String>()

    @Before
    fun makeDocument() {
        document = temp.newFile("talk.pptx").apply { writeText("Hello world") }
    }

    /** A fake engine that reads the file it is given, as [FakeSlidesDeck] writes it. */
    private fun model() = SlidesEditorViewModel(
        app,
        { file, _ ->
            FakeSlidesDeck(file, file.readText().split('\u000C')).also {
                it.asks = asks
                deck = it
            }
        },
        Dispatchers.Unconfined,
        Dispatchers.Unconfined,
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun SlidesEditorViewModel.opened(): SlidesEditorViewModel {
        start(Uri.fromFile(document).toString())
        idle()
        look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return this
    }

    private fun type(vm: SlidesEditorViewModel, text: String) {
        assertTrue(vm.tap(TEXT_BOX.x + 11 * CHAR_WIDTH, TEXT_BOX.y + LINE_HEIGHT / 2))
        vm.perform { commitText(text, 1) }
        idle()
    }

    private fun save(vm: SlidesEditorViewModel): Pair<Boolean, String?> {
        val result = AtomicReference<Pair<Boolean, String?>>()
        vm.save { ok, message -> result.set(ok to message?.asString(app)) }
        idle()
        vm.saveQuestion?.answer?.invoke(true)
        idle()
        return result.get()
    }

    private fun kept() = SlideRecovery(app).find(Uri.fromFile(document))

    private fun passTime() {
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
    }

    @Test
    fun changes_are_kept_a_moment_after_they_are_made() {
        val vm = model().opened()
        assertNull(kept())
        type(vm, "!")
        passTime()
        assertEquals("Hello world!", kept()!!.file.readText())
        assertEquals("Hello world", document.readText())
    }

    @Test
    fun an_app_stopped_keeps_the_changes_at_once() {
        val vm = model().opened()
        type(vm, "!")
        vm.keepNow()
        idle()
        assertEquals("Hello world!", kept()!!.file.readText())
    }

    @Test
    fun the_next_opening_offers_the_changes_and_saving_writes_them() {
        val first = model().opened()
        type(first, "!")
        first.keepNow()
        idle()

        val next = model().opened()
        assertNotNull(next.recoveryOffer)
        next.recoveryOffer!!(true)
        idle()
        assertEquals("Hello world!", deck.text())
        assertTrue(next.dirty)
        assertTrue(save(next).first)
        assertEquals("Hello world!", document.readText())
        assertNull(kept())
    }

    @Test
    fun changes_given_up_at_the_offer_are_gone_and_the_document_opens_as_it_is() {
        val first = model().opened()
        type(first, "!")
        first.keepNow()
        idle()
        val next = model().opened()
        next.recoveryOffer!!(false)
        idle()
        assertEquals("Hello world", deck.text())
        assertFalse(next.dirty)
        assertNull(kept())
    }

    @Test
    fun leaving_and_discarding_removes_them() {
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>) = model() as T
            },
        )[SlidesEditorViewModel::class.java].opened()
        type(vm, "!")
        vm.keepNow()
        idle()
        vm.discardChanges()
        store.clear()
        idle()
        assertNull(kept())
    }

    @Test
    fun a_screen_destroyed_by_the_system_keeps_the_changes() {
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>) = model() as T
            },
        )[SlidesEditorViewModel::class.java].opened()
        type(vm, "!")
        store.clear()
        idle()
        assertEquals("Hello world!", kept()!!.file.readText())
    }

    @Test
    fun a_document_changed_meanwhile_is_not_overwritten_and_the_changes_stay() {
        val first = model().opened()
        type(first, "!")
        first.keepNow()
        idle()
        document.writeText("Changed elsewhere")
        val next = model().opened()
        next.recoveryOffer!!(true)
        idle()
        val (ok, message) = save(next)
        assertFalse(ok)
        assertEquals(app.getString(R.string.slides_changed_outside), message)
        assertEquals("Changed elsewhere", document.readText())
        assertEquals("Hello world!", kept()!!.file.readText())
    }

    @Test
    fun a_save_that_fails_keeps_the_work_and_says_why() {
        val vm = model().opened()
        type(vm, "!")
        document.writeText("Changed elsewhere")
        val (ok, message) = save(vm)
        assertFalse(ok)
        assertEquals(app.getString(R.string.slides_changed_outside), message)
        assertTrue(vm.dirty)
        vm.keepNow()
        idle()
        assertEquals("Hello world!", kept()!!.file.readText())
    }

    @Test
    fun restored_changes_still_ask_what_their_save_would_remove() {
        asks = listOf("removesSignature")
        val first = model().opened()
        type(first, "!")
        first.keepNow()
        idle()
        assertEquals(listOf("removesSignature"), kept()!!.asks)
        asks = emptyList()
        val next = model().opened()
        next.recoveryOffer!!(true)
        idle()
        next.save { _, _ -> }
        idle()
        assertEquals(listOf("removesSignature"), next.saveQuestion!!.asks)
        assertEquals("Hello world", document.readText())
    }
}

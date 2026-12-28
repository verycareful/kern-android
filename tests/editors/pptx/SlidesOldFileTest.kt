// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModel
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Problem
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/** What a file in the old format starts with, for the fake engine. */
private const val OLD_CONTENT = "OLD"

/** A presentation read from an old `.ppt` file: it is saved as a new file, and the old one is never written. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesOldFileTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var original: File
    private lateinit var deck: FakeSlidesDeck
    private var asks = emptyList<String>()
    private val notCarried = listOf(Problem(256, "a sound"), Problem(null, "a picture style"))

    @Before
    fun makeDocument() {
        original = temp.newFile("talk.ppt").apply { writeText("Hello world") }
    }

    /**
     * Reads the file it is given, as [FakeSlidesDeck] writes it; a `.ppt` it opens as converted, as the engine does an
     * old presentation, by what it holds.
     */
    private fun model() = SlidesEditorViewModel(
        app,
        { file, _ ->
            val old = file.extension == "ppt" || file.readText().startsWith(OLD_CONTENT)
            FakeSlidesDeck(file, file.readText().split('\u000C'), converted = old, notCarried = if (old) notCarried else emptyList())
                .also {
                    it.asks = asks
                    deck = it
                }
        },
        Dispatchers.Unconfined,
        Dispatchers.Unconfined,
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun SlidesEditorViewModel.opened(file: File = original): SlidesEditorViewModel {
        start(Uri.fromFile(file).toString())
        idle()
        look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return this
    }

    private fun type(vm: SlidesEditorViewModel, text: String) {
        assertTrue(vm.tap(TEXT_BOX.x + 11 * CHAR_WIDTH, TEXT_BOX.y + LINE_HEIGHT / 2))
        vm.perform { commitText(text, 1) }
        idle()
        vm.endEditing()
    }

    private fun save(vm: SlidesEditorViewModel): Pair<Boolean, String?> {
        val result = AtomicReference<Pair<Boolean, String?>>()
        vm.save { ok, message -> result.set(ok to message?.asString(app)) }
        idle()
        return result.get()
    }

    private fun saveAs(vm: SlidesEditorViewModel, target: File): Pair<Boolean, String?> {
        val result = AtomicReference<Pair<Boolean, String?>>()
        vm.exportTo(Uri.fromFile(target)) { ok, message -> result.set(ok to message?.asString(app)) }
        idle()
        return result.get()
    }

    private fun unchanged() = assertArrayEquals("Hello world".toByteArray(), original.readBytes())

    @Test
    fun an_old_presentation_says_so_and_offers_a_new_name() {
        val vm = model().opened()
        assertTrue(vm.converted)
        assertEquals(notCarried, vm.notCarried)
        assertEquals("talk.pptx", vm.saveName)
        assertFalse(vm.dirty)
    }

    @Test
    fun saving_a_ppt_never_writes_the_original() {
        val vm = model().opened()
        type(vm, "!")
        assertFalse(save(vm).first)
        unchanged()
        assertEquals(false to app.getString(R.string.slides_old_kept), saveAs(vm, original))
        unchanged()

        val new = temp.newFile("talk.pptx")
        assertTrue(saveAs(vm, new).first)
        unchanged()
        assertEquals("Hello world!", new.readText())
        assertFalse(vm.converted)
        assertFalse(vm.dirty)
        assertEquals(Uri.fromFile(new), vm.fileUri)
        assertEquals("talk.pptx", vm.fileName)

        type(vm, "?")
        assertTrue(save(vm).first)
        assertEquals("Hello world?!", new.readText())
        unchanged()
    }

    @Test
    fun an_old_file_under_a_new_name_is_saved_as_a_new_file_too() {
        // The engine knows an old file by what it holds, whatever it is called.
        val misnamed = temp.newFile("misnamed.pptx").apply { writeText("$OLD_CONTENT deck") }
        val vm = model().opened(misnamed)
        assertTrue(vm.converted)
        val new = temp.newFile("new.pptx")
        assertTrue(saveAs(vm, new).first)
        assertEquals("$OLD_CONTENT deck", new.readText())
        assertFalse(vm.converted)
        assertEquals("$OLD_CONTENT deck", misnamed.readText())
    }

    @Test
    fun a_target_that_holds_the_original_under_another_name_is_not_written() {
        val vm = model().opened()
        type(vm, "!")
        val twin = temp.newFile("twin.pptx").apply { writeText("Hello world") }
        assertEquals(false to app.getString(R.string.slides_old_kept), saveAs(vm, twin))
        assertEquals("Hello world", twin.readText())
        assertTrue(vm.converted)
        assertTrue(vm.dirty)
    }

    @Test
    fun an_old_presentation_with_macros_offers_a_macro_enabled_name() {
        asks = listOf("dropsMacros")
        val vm = model().opened()
        assertEquals("talk.pptm", vm.saveName)
        val new = temp.newFile("talk.pptm")
        assertTrue(saveAs(vm, new).first)
        unchanged()
    }

    @Test
    fun a_new_file_that_cannot_be_written_leaves_the_deck_unsaved() {
        val vm = model().opened()
        type(vm, "!")
        val folder = temp.newFolder("not-a-file.pptx")
        assertFalse(saveAs(vm, folder).first)
        assertTrue(vm.converted)
        assertTrue(vm.dirty)
        unchanged()
    }

    @Test
    fun unsaved_changes_to_an_old_presentation_stay_converted_when_restored() {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = model() as T
        }
        val first = ViewModelProvider(store, factory)[SlidesEditorViewModel::class.java].opened()
        type(first, "!")
        first.keepNow()
        idle()
        store.clear()

        val again = model()
        again.start(Uri.fromFile(original).toString())
        idle()
        assertNotNull(again.recoveryOffer)
        again.recoveryOffer!!(true)
        idle()
        assertTrue(again.converted)
        assertEquals(notCarried, again.notCarried)
        assertFalse(save(again).first)
        unchanged()
        val new = temp.newFile("talk.pptx")
        assertTrue(saveAs(again, new).first)
        assertEquals("Hello world!", new.readText())
        unchanged()
    }
}

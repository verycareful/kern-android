// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.snapshots.Snapshot
import dev.kern.shared.spell.Spelling
import dev.kern.shared.spell.FakeSpellEngine
import java.time.Duration
import android.content.ClipboardManager
import android.net.Uri
import android.os.Looper
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.activity.ComponentActivity
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Toggle
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A deck open in the editor, over a fake engine: tapping and typing, keys, saving, rotation and low memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesEditorViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun model(texts: List<String> = listOf("Hello world", "Second")) = SlidesEditorViewModel(
        app,
        { file, _ -> FakeSlidesDeck(file, texts).also { deck = it } },
        Dispatchers.Unconfined,
        Dispatchers.Unconfined,
    )

    private fun opened(texts: List<String> = listOf("Hello world", "Second")): SlidesEditorViewModel {
        val vm = model(texts)
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The slide point of the caret at [offset] of the first line. */
    private fun SlidesEditorViewModel.tapAt(offset: Int) =
        tap(TEXT_BOX.x + offset * CHAR_WIDTH, TEXT_BOX.y + LINE_HEIGHT / 2)

    private fun press(vm: SlidesEditorViewModel, code: Int, meta: Int = 0) {
        vm.key(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
        idle()
    }

    private fun save(vm: SlidesEditorViewModel): Pair<Boolean, String?> {
        val result = AtomicReference<Pair<Boolean, String?>>()
        vm.save { ok, message -> result.set(ok to message?.asString(app)) }
        idle()
        return result.get()
    }

    @Test
    fun a_deck_opens_with_its_slides_and_pictures_of_the_shown_one() {
        val vm = opened()
        assertFalse(vm.loading)
        assertNull(vm.error)
        assertEquals("talk.pptx", vm.fileName)
        assertEquals(2, vm.slides.size)
        assertEquals(setOf(0L, TEXT_LAYER), vm.pictures.whole.keys.map { it.layer }.toSet())
    }

    @Test
    fun the_library_missing_is_said_not_a_crash() {
        // The engine is not in a unit test's JVM, so the real opener finds no library.
        val vm = SlidesEditorViewModel(app, KernkraftDeckOpener(app), Dispatchers.Unconfined, Dispatchers.Unconfined)
        vm.start(Uri.fromFile(document).toString())
        idle()
        assertFalse(vm.loading)
        assertEquals(app.getString(R.string.slides_engine_missing), vm.error!!.asString(app))
        assertEquals("talk.pptx", vm.fileName)
    }

    @Test
    fun a_tap_in_a_text_box_puts_the_caret_there_and_typing_goes_in() {
        val vm = opened()
        assertTrue(vm.tapAt(5))
        assertEquals(5, vm.editor!!.state.focus)
        vm.perform { commitText(",", 1) }
        assertEquals("Hello, world", deck.text())
        assertTrue(vm.dirty)
        assertTrue(vm.canUndo)
        assertNotNull(vm.overlay.caret)
    }

    @Test
    fun a_read_only_presentation_takes_no_change() {
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, listOf("Hello world"), lockedFile = true).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        assertTrue(vm.readOnly)
        vm.tapAt(5)
        vm.perform { commitText(",", 1) }
        press(vm, KeyEvent.KEYCODE_DEL)
        vm.toggleBold()
        vm.setPassword("secret")
        idle()
        assertEquals("Hello world", deck.text())
        assertNull(deck.password)
        assertFalse(vm.dirty)
    }

    @Test
    fun a_tap_off_the_text_ends_typing() {
        val vm = opened()
        vm.tapAt(5)
        assertFalse(vm.tap(20f, 20f))
        assertNull(vm.editor)
    }

    @Test
    fun a_long_press_selects_the_word_and_the_handles_stand_at_its_ends() {
        val vm = opened()
        assertTrue(vm.longPress(TEXT_BOX.x + 8 * CHAR_WIDTH, TEXT_BOX.y + 5f))
        assertEquals("world", vm.editor!!.state.selected)
        assertEquals(TEXT_BOX.x + 6 * CHAR_WIDTH, vm.overlay.from!!.topX, 0.01f)
        assertEquals(TEXT_BOX.x + 11 * CHAR_WIDTH, vm.overlay.to!!.topX, 0.01f)
        vm.dragSelection(start = true, TEXT_BOX.x, TEXT_BOX.y + 5f)
        assertEquals("Hello world", vm.editor!!.state.selected)
    }

    @Test
    fun hardware_keys_move_delete_and_undo() {
        val vm = opened()
        vm.tapAt(11)
        press(vm, KeyEvent.KEYCODE_DEL)
        assertEquals("Hello worl", deck.text())
        press(vm, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON)
        press(vm, KeyEvent.KEYCODE_FORWARD_DEL)
        assertEquals("Hello orl", deck.text())
        press(vm, KeyEvent.KEYCODE_MOVE_HOME)
        press(vm, KeyEvent.KEYCODE_A)
        assertEquals("aHello orl", deck.text())
        press(vm, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
        assertEquals("Hello orl", deck.text())
        press(vm, KeyEvent.KEYCODE_Y, KeyEvent.META_CTRL_ON)
        assertEquals("aHello orl", deck.text())
    }

    @Test
    fun cut_and_paste_go_through_the_clipboard() {
        val vm = opened()
        vm.longPress(TEXT_BOX.x + 2 * CHAR_WIDTH, TEXT_BOX.y + 5f)
        press(vm, KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON)
        assertEquals(" world", deck.text())
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        assertEquals("Hello", clipboard.primaryClip!!.getItemAt(0).text.toString())
        press(vm, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON)
        press(vm, KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON)
        assertEquals(" worldHello", deck.text())
    }

    @Test
    fun page_keys_turn_slides_when_nothing_is_typed() {
        val vm = opened()
        press(vm, KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(1, vm.currentSlide)
    }

    @Test
    fun rotation_keeps_caret_and_unsaved_text() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = model() as T
        }
        val vm = ViewModelProvider(activity.get(), factory)[SlidesEditorViewModel::class.java]
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        vm.tapAt(5)
        vm.perform { commitText("!", 1) }
        activity.recreate()
        idle()
        val after = ViewModelProvider(activity.get(), factory)[SlidesEditorViewModel::class.java]
        assertSame(vm, after)
        // The screen drawn again asks for the deck again, which must not read it anew.
        after.start(Uri.fromFile(document).toString())
        idle()
        assertEquals(6, after.editor!!.state.focus)
        assertEquals("Hello! world", deck.text())
        assertTrue(after.dirty)
        assertFalse(deck.closed)
    }

    @Test
    fun low_memory_drops_pictures_not_edits() {
        val vm = opened()
        vm.tapAt(5)
        vm.perform { commitText("!", 1) }
        press(vm, KeyEvent.KEYCODE_ESCAPE)
        press(vm, KeyEvent.KEYCODE_PAGE_DOWN)
        vm.thumbnail(256)
        idle()
        assertTrue(vm.pictures.whole.keys.any { it.slide == 256 })
        val renders = deck.renders
        vm.trimMemory(everything = false)
        idle()
        assertTrue(vm.pictures.whole.keys.none { it.slide == 256 })
        assertTrue(vm.pictures.thumbnails.isEmpty())
        assertTrue(vm.pictures.whole.keys.any { it.slide == 257 })
        assertEquals(renders, deck.renders)
        vm.trimMemory(everything = true)
        idle()
        // What is on screen is painted again, and the typed text is still there.
        assertTrue(deck.renders > renders)
        assertEquals("Hello! world", deck.text())
        assertTrue(vm.dirty)
    }

    @Test
    fun saving_writes_over_the_document_and_clears_the_unsaved_mark() {
        val vm = opened(listOf("Hello"))
        vm.tapAt(5)
        vm.perform { commitText("!", 1) }
        assertEquals(true to null, save(vm))
        assertEquals("Hello!", document.readText())
        assertFalse(vm.dirty)
    }

    @Test
    fun a_document_changed_by_another_app_is_not_overwritten() {
        val vm = opened(listOf("Hello"))
        vm.tapAt(5)
        vm.perform { commitText("!", 1) }
        document.writeText("changed elsewhere")
        val (ok, message) = save(vm)
        assertFalse(ok)
        assertEquals(app.getString(R.string.slides_changed_outside), message)
        assertEquals("changed elsewhere", document.readText())
        assertTrue(vm.dirty)
    }

    @Test
    fun what_a_save_would_remove_is_asked_first() {
        val vm = opened(listOf("Hello"))
        deck.asks = listOf("removesSignature")
        val result = AtomicReference<Boolean>()
        vm.save { ok, _ -> result.set(ok) }
        idle()
        assertEquals("as it was", document.readText())
        assertEquals(listOf("removesSignature"), vm.saveQuestion!!.asks)
        vm.saveQuestion!!.answer(true)
        idle()
        assertTrue(result.get())
        assertEquals("Hello", document.readText())
    }

    @Test
    fun save_as_writes_a_copy_and_leaves_the_document() {
        val vm = opened(listOf("Hello"))
        val copy = temp.newFile("copy.pptx")
        val result = AtomicReference<Boolean>()
        vm.exportTo(Uri.fromFile(copy)) { ok, _ -> result.set(ok) }
        idle()
        assertTrue(result.get())
        assertEquals("Hello", copy.readText())
        assertEquals("as it was", document.readText())
    }

    @Test
    fun the_toolbar_formats_what_is_selected() {
        val vm = opened()
        vm.longPress(TEXT_BOX.x + 2 * CHAR_WIDTH, TEXT_BOX.y + 5f)
        assertEquals(Toggle.OFF, vm.overlay.style.bold)
        assertEquals(18f, vm.overlay.style.size)
        vm.toggleBold()
        assertEquals(true, deck.styles.single().third.bold)
    }

    @Test
    fun the_working_copy_keeps_the_kind_of_the_deck() {
        assertEquals("deck.pptm", deckFileName("talk.PPTM"))
        assertEquals("deck.pptx", deckFileName("no ending"))
    }

    @Test
    fun a_misspelt_word_on_a_slide_is_marked_picked_and_replaced() {
        val prefs = app.getSharedPreferences("slides-spelling-test", 0)
        val spelling = Spelling(FakeSpellEngine(), prefs, temp.newFolder("dictionaries")) { true }
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, listOf("teh cat")).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
            spelling,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        // With no screen composed, the changes to watched state are announced by hand.
        val later = {
            repeat(2) {
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            }
        }
        later()
        assertEquals(listOf("teh"), vm.misspelt.map { it.first.word })
        vm.tapAt(1)
        later()
        assertEquals("teh", vm.spell.picked?.word)
        vm.replaceWord(vm.spell.picked!!, "the")
        later()
        assertEquals("the cat", vm.editor?.state?.text)
        assertTrue(vm.misspelt.isEmpty())
        prefs.edit().clear().commit()
    }
    @Test
    fun the_file_an_object_embeds_is_copied_where_it_is_picked() {
        val vm = opened()
        assertEquals("budget.xlsx", vm.embeddedName(2))
        val picked = temp.newFile("saved.xlsx")
        vm.saveEmbedded(2, Uri.fromFile(picked))
        idle()
        assertEquals("cells of 2", picked.readText())
    }
}

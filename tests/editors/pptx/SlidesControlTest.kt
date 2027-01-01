// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.SlideEdit
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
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

private val NAME_BOX = Box(100f, 300f, 200f, 40f)
private val GREET_BUTTON = Box(100f, 400f, 120f, 60f)
private const val NAME = 21
private const val GREET = 22

/** A slide's text box controls, typed into where they stand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesControlTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var deck: FakeSlidesDeck

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun opened(lockedFile: Boolean = false): SlidesEditorViewModel {
        val document = temp.newFile("talk.pptm").apply { writeText("as it was") }
        val vm = SlidesEditorViewModel(
            app,
            { file, _ ->
                FakeSlidesDeck(file, listOf("Hello world"), lockedFile = lockedFile).also {
                    deck = it
                    it.controls = listOf(
                        control(NAME, ControlKind.TEXT_BOX, "TextBox1", NAME_BOX, "Sam", multiLine = true),
                        control(GREET, ControlKind.COMMAND_BUTTON, "CommandButton1", GREET_BUTTON, "Greet me"),
                    )
                }
            },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun SlidesEditorViewModel.tapOn(box: Box) = tap(box.x + box.width / 2, box.y + box.height / 2)

    private fun put() = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().map { it.op }

    @Test
    fun a_tap_types_into_a_text_box_and_one_elsewhere_keeps_what_was_typed() {
        val vm = opened()
        vm.tapOn(NAME_BOX)
        assertEquals("Sam", vm.controlTyping!!.text)
        assertTrue(vm.objects.selected.isEmpty())
        vm.controlTyping!!.text = "Sam\nand Ann"
        assertTrue(put().isEmpty())
        vm.tap(800f, 500f)
        assertNull(vm.controlTyping)
        // The control holds lines as Windows ends them.
        assertEquals(listOf<ObjectOp>(ObjectOp.SetControl(NAME, "Sam\r\nand Ann")), put())
        assertTrue(vm.dirty)
    }

    @Test
    fun a_box_left_as_it_was_changes_nothing() {
        val vm = opened()
        vm.tapOn(NAME_BOX)
        vm.endEditing()
        assertTrue(put().isEmpty())
    }

    @Test
    fun a_button_is_neither_selected_nor_typed_into() {
        val vm = opened()
        vm.tapOn(GREET_BUTTON)
        assertNull(vm.controlTyping)
        assertTrue(vm.objects.selected.isEmpty())
    }

    @Test
    fun saving_keeps_what_is_being_typed() {
        val vm = opened()
        vm.tapOn(NAME_BOX)
        vm.controlTyping!!.text = "Ann"
        vm.save { _, _ -> }
        idle()
        assertNull(vm.controlTyping)
        assertEquals(listOf<ObjectOp>(ObjectOp.SetControl(NAME, "Ann")), put())
    }

    @Test
    fun a_read_only_deck_types_into_nothing() {
        val vm = opened(lockedFile = true)
        vm.tapOn(NAME_BOX)
        assertNull(vm.controlTyping)
        vm.typeInControl(NAME)
        assertNull(vm.controlTyping)
    }

    @Test
    fun what_is_typed_in_a_show_is_put_into_the_deck() {
        val vm = opened()
        vm.startShow(vm.slides.first().id)
        idle()
        vm.show.press(NAME_BOX.x + 10, NAME_BOX.y + 10)
        assertNotNull(vm.show.typing)
        vm.show.typing!!.text = "Ann"
        vm.show.next()
        idle()
        assertNull(vm.show.typing)
        assertEquals(listOf<ObjectOp>(ObjectOp.SetControl(NAME, "Ann")), put())
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ActiveX controls read, changed and pressed by the engine itself through the bridge. `controls.pptm` beside this file
 * is one slide made with the engine's test builders: a label, a text box and a button whose handler writes what the text
 * box holds into the label. Skipped like [KernkraftDeckEngineTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesControlEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun opened(): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File("tests/slides-bridge/controls.pptm").copyTo(temp.newFile("controls.pptm"), overwrite = true)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy")
    }

    private fun KernkraftDeck.control(kind: ControlKind): SlideControl =
        slide(opened.slides.first().id).controls.single { it.kind == kind }

    @Test
    fun the_controls_of_a_slide_are_layers_with_what_they_say() {
        opened().use { deck ->
            val id = deck.opened.slides.first().id
            val slide = deck.slide(id)
            assertEquals(
                listOf(ControlKind.LABEL, ControlKind.TEXT_BOX, ControlKind.COMMAND_BUTTON),
                slide.controls.map { it.kind },
            )
            assertEquals("Greet me", deck.control(ControlKind.COMMAND_BUTTON).caption)
            assertEquals(Box(40f, 120f, 200f, 40f), deck.control(ControlKind.TEXT_BOX).box)
            val layers = slide.layers.filter { it.kind == "control" }
            assertEquals(slide.controls.map { it.shape }, layers.map { it.shape })
            for (layer in layers) {
                deck.render(id, layer.id, layer.revision, 1.0, null, 1, ByteBuffer.allocateDirect(4 shl 20))
            }
        }
    }

    @Test
    fun what_is_typed_into_a_text_box_is_one_step_of_undo() {
        opened().use { deck ->
            val id = deck.opened.slides.first().id
            val before = deck.control(ControlKind.TEXT_BOX)
            val changes = deck.edit(listOf(SlideEdit.Objects(id, ObjectOp.SetControl(before.shape, "Ann"))), null)
            assertTrue(changes.modified)
            assertEquals("Ann", deck.control(ControlKind.TEXT_BOX).text)
            deck.undo()
            assertEquals(before.text, deck.control(ControlKind.TEXT_BOX).text)
        }
    }

    @Test
    fun a_press_of_the_button_in_a_show_asks_for_its_handler_which_reads_the_text_box() {
        opened().use { deck ->
            val id = deck.opened.slides.first().id
            val box = deck.control(ControlKind.TEXT_BOX)
            val button = deck.control(ControlKind.COMMAND_BUTTON)
            deck.edit(listOf(SlideEdit.Objects(id, ObjectOp.SetControl(box.shape, "Ann"))), null)
            deck.show(ShowOp.Start(id))

            val typed = deck.show(ShowOp.Click(LayerOrigin.SLIDE, box.shape, box.box.x + 5, box.box.y + 5))
            assertEquals(ShowMove.Stay, typed.move)
            val pressed = deck.show(ShowOp.Click(LayerOrigin.SLIDE, button.shape, button.box.x + 5, button.box.y + 5))
            val refused = pressed.move as ShowMove.Refused
            assertEquals("Slide1.CommandButton1_Click", refused.macro)
            assertTrue(deck.macros().isClickHandler(refused.macro!!))

            val run = deck.runMacro(refused.macro!!, null, id) { null }
            assertNull(run.error)
            assertEquals("Hello, Ann", deck.control(ControlKind.LABEL).caption)
        }
    }
}

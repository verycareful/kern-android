// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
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
 * Macros run by the engine itself through the bridge. `macros.pptm` beside this file is a two slide deck made for the
 * test, with one module: `Ask` (InputBox, then MsgBox), `Fail` (changes, then calls Shell), `Forever` (a loop) and
 * `Jump`, which takes the pressed shape. Skipped like [KernkraftDeckEngineTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesMacroEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun opened(): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File("tests/slides-bridge/macros.pptm").copyTo(temp.newFile("macros.pptm"), overwrite = true)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy")
    }

    private fun KernkraftDeck.firstText(): String {
        val slide = opened.slides.first().id
        return paragraphs(Target(slide, 2)).joinToString("\n")
    }

    @Test
    fun a_macros_boxes_are_answered_and_its_changes_undo_as_one_step() {
        opened().use { deck ->
            val found = deck.macros()
            assertEquals(listOf("Module1"), found.modules.map { it.name })
            assertEquals(
                listOf("Module1.Ask", "Module1.Fail", "Module1.Forever", "Module1.Jump"),
                found.macros.map { it.name },
            )
            assertEquals(listOf(false, false, false, true), found.macros.map { it.takesShape })
            assertEquals(listOf(NoticeKind.REFUSED), found.notices.map { it.kind })

            val events = mutableListOf<MacroEvent>()
            val run = deck.runMacro("Module1.Ask", null, deck.opened.slides.first().id) { event ->
                events += event
                when (event) {
                    is MacroEvent.Input -> MacroAnswer.Text("Ada")
                    is MacroEvent.Message -> MacroAnswer.Button(6)
                    else -> null
                }
            }
            assertNull(run.error)
            assertTrue(run.changes.modified)
            assertEquals("Ada", deck.firstText())
            assertTrue(events.any { it is MacroEvent.Changed })
            val message = events.filterIsInstance<MacroEvent.Message>().single()
            assertEquals("Done" to 4, message.prompt to message.buttons)
            deck.undo()
            assertEquals("before", deck.firstText())
        }
    }

    @Test
    fun a_refused_call_asks_whether_to_keep_and_undo_takes_it_back() {
        opened().use { deck ->
            val run = deck.runMacro("Fail", null, null) { event ->
                if (event is MacroEvent.Keep) MacroAnswer.Keep(false) else null
            }
            assertEquals(FailureKind.REFUSED, run.error?.kind)
            assertEquals("shell", run.error?.name?.lowercase())
            assertEquals(false, run.kept)
            assertEquals("before", deck.firstText())
        }
    }

    @Test
    fun a_loop_is_stopped_from_another_thread() {
        opened().use { deck ->
            val stopper = Thread {
                Thread.sleep(200)
                deck.stopMacro()
            }
            stopper.start()
            val run = deck.runMacro("Forever", null, null) { null }
            stopper.join()
            assertEquals(FailureKind.STOPPED, run.error?.kind)
        }
    }

    @Test
    fun a_shape_macro_moves_the_show() {
        opened().use { deck ->
            val (first, second) = deck.opened.slides.map { it.id }
            deck.show(ShowOp.Start(first))
            val moves = mutableListOf<ShowStanding>()
            val run = deck.runMacro("Module1.Jump", MacroShape(first, 2), first) { event ->
                if (event is MacroEvent.Show) moves += event.standing
                null
            }
            assertNull(run.error)
            assertEquals(second, moves.last().slide)
        }
    }
}

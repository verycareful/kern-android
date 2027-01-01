// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The macro requests and answers, as kernkraft-slides-engine writes and reads them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesMacroWireTest {

    @Test
    fun a_decks_macros_are_read_with_their_code_and_notices() {
        val found = MacroWire.macros(
            SlidesWire.answer(
                """{"ok":true,"modules":[{"name":"Module1","kind":"standard","source":"Sub A()\nEnd Sub"}],
                   "macros":[{"name":"Module1.A","takesShape":false},{"name":"Module1.B","takesShape":true}],
                   "notices":[{"kind":"hiddenText","module":"Module1","line":4,"name":"Chr"}],"problem":null}""",
            ),
        )
        assertTrue(found.present)
        assertEquals(listOf(MacroModule("Module1", "Sub A()\nEnd Sub")), found.modules)
        assertEquals(listOf(Macro("Module1.A", false), Macro("Module1.B", true)), found.macros)
        assertEquals(listOf(MacroNotice(NoticeKind.HIDDEN_TEXT, "Module1", 4, "Chr")), found.notices)
        assertNull(found.problem)
        assertEquals("Module1.B", found.named("b")?.name)
        assertEquals("Module1.A", found.named("MODULE1.a")?.name)
        assertNull(found.named("C"))

        val none = MacroWire.macros(SlidesWire.answer("""{"ok":true,"modules":[],"macros":[],"notices":[],"problem":null}"""))
        assertEquals(false, none.present)
    }

    @Test
    fun a_failure_and_a_run_are_read() {
        val run = MacroWire.run(
            SlidesWire.answer(
                """{"ok":true,"redrawn":[],"layers":[],"modified":true,"undo":"macro","redo":null,
                   "error":{"kind":"refused","module":"Module1","line":8,"number":null,"name":"Shell","message":"no"},"kept":false}""",
            ),
        )
        assertEquals(MacroFailure(FailureKind.REFUSED, "Module1", 8, "Shell", "no"), run.error)
        assertEquals(false, run.kept)
        assertTrue(run.changes.modified)
        assertTrue(run.changes.canUndo)

        val fine = MacroWire.run(
            SlidesWire.answer("""{"ok":true,"redrawn":[],"layers":[],"modified":false,"undo":null,"redo":null,"error":null,"kept":true}"""),
        )
        assertNull(fine.error)
    }

    private fun event(json: String) = MacroWire.event(JSONObject(json))

    @Test
    fun events_are_read_and_answers_written_as_the_engine_has_them() {
        assertEquals(MacroEvent.Message("p", 4, "t"), event("""{"type":"message","prompt":"p","buttons":4,"title":"t"}"""))
        assertEquals(MacroEvent.Input("p", "t", "d"), event("""{"type":"input","prompt":"p","title":"t","default":"d"}"""))
        assertEquals(MacroEvent.Print("x"), event("""{"type":"print","line":"x"}"""))
        val changed = event("""{"type":"changed","redrawn":[256],"layers":[],"modified":true,"undo":null,"redo":null}""")
        assertEquals(listOf(256), (changed as MacroEvent.Changed).changes.redrawn)
        val moved = event("""{"type":"show","move":{"type":"exit"},"slide":null}""")
        assertEquals(ShowMove.Exit, (moved as MacroEvent.Show).standing.move)
        val keep = event("""{"type":"keep","error":{"kind":"stopped","module":null,"line":null,"number":null,"name":null,"message":"s"}}""")
        assertEquals(FailureKind.STOPPED, (keep as MacroEvent.Keep).error.kind)

        assertEquals("""{"button":7}""", MacroWire.answer(MacroAnswer.Button(7)).toString())
        assertEquals("""{"text":""}""", MacroWire.answer(MacroAnswer.Text("")).toString())
        assertEquals("""{"keep":false}""", MacroWire.answer(MacroAnswer.Keep(false)).toString())
    }

    @Test
    fun the_exchange_hands_the_screen_each_event_and_null_leaves_it_unanswered() {
        val seen = mutableListOf<MacroEvent>()
        val answered = MacroExchange { seen += it; MacroAnswer.Button(1) }
        assertEquals("""{"button":1}""", answered.exchange("""{"type":"message","prompt":"p","buttons":0,"title":""}"""))
        assertNull(MacroExchange { null }.exchange("""{"type":"print","line":"x"}"""))
        assertEquals(listOf<MacroEvent>(MacroEvent.Message("p", 0, "")), seen)
    }
}

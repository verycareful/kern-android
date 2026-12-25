// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The JSON of the slides engine, as kernkraft-slides-engine reads and answers it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesWireTest {

    @Test
    fun a_refusal_carries_its_kind_and_words() {
        val error = assertThrows(SlidesException::class.java) {
            SlidesWire.answer("""{"ok":false,"kind":"NoText","message":"shape 4 has no text"}""")
        }
        assertEquals("NoText", error.kind)
        assertEquals("shape 4 has no text", error.message)
    }

    @Test
    fun an_open_answer_gives_the_slides_and_how_they_are_drawn() {
        val opened = SlidesWire.opened(
            JSONObject(
                """{"ok":true,"handle":1,"slides":[{"id":256,"name":"Start","hidden":true}],"width":960.0,"height":540.0,
                "readOnly":false,"replacedFonts":[{"family":"Aptos","by":"Carlito"}],"problems":[{"slide":null,"what":"x"}],
                "backend":{"gpu":false,"reason":"AfterCrash","detail":"d"}}""",
            ),
        )
        assertEquals(listOf(SlideRef(256, "Start", true)), opened.slides)
        assertEquals(listOf(ReplacedFont("Aptos", "Carlito")), opened.replacedFonts)
        assertEquals(listOf(Problem(null, "x")), opened.problems)
        assertEquals(Backend(gpu = false, reason = "AfterCrash", detail = "d"), opened.backend)
    }

    @Test
    fun a_range_names_its_body_and_cell() {
        val range = SlidesWire.range(Target(256, 3, 1 to 2), Position(0, 1), Position(2, 3))
        assertEquals(
            JSONObject("""{"target":{"slide":256,"shape":3,"cell":[1,2]},"from":{"paragraph":0,"offset":1},"to":{"paragraph":2,"offset":3}}""")
                .toString(),
            range.toString(),
        )
        assertEquals(Target(256, 3, 1 to 2), SlidesWire.target(range.getJSONObject("target")))
    }

    @Test
    fun movements_and_looks_are_written_as_the_engine_reads_them() {
        assertEquals("wordBack", SlidesWire.movement(Movement.WordBack))
        assertEquals("""{"lineUp":12.5}""", SlidesWire.movement(Movement.LineUp(12.5)).toString())
        assertEquals(
            """{"bold":true,"size":24,"colour":{"rgb":"FF0000"}}""",
            SlidesWire.runChange(RunChange(bold = true, size = 24f, colour = "FF0000")).toString(),
        )
    }

    @Test
    fun a_change_answer_says_what_to_draw_again_and_where_the_caret_is() {
        val changes = SlidesWire.changes(
            JSONObject(
                """{"ok":true,"redrawn":[],"width":960,"height":540,"sections":[],"shapes":[],
                "layers":[{"slide":256,"layer":12884901890,"revision":2}],"slides":null,
                "caret":{"paragraph":0,"offset":4,"target":{"slide":256,"shape":2,"cell":null}},
                "modified":true,"undo":"typing","redo":null}""",
            ),
        )
        assertEquals(listOf(LayerRevision(256, 12884901890, 2)), changes.layers)
        assertEquals(Target(256, 2), changes.caretTarget)
        assertEquals(Position(0, 4), changes.caret)
        assertNull(changes.slides)
        assertEquals(true, changes.canUndo)
        assertEquals(false, changes.canRedo)
    }

    @Test
    fun a_look_over_a_selection_reads_mixed_and_unknown_parts() {
        val style = SlidesWire.style(
            JSONObject("""{"ok":true,"bold":"mixed","italic":"on","underline":"off","size":null,"align":"center"}"""),
        )
        assertEquals(TextStyle(Toggle.MIXED, Toggle.ON, Toggle.OFF, null, Align.CENTER), style)
    }
}

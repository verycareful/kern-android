// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun a_models_turns_views_and_frames_are_written_and_read_as_the_engine_has_them() {
        val turned = SlidesWire.edit(SlideEdit.Objects(256, ObjectOp.RotateModel(4, 30.0, -5.0))).getJSONObject("op")
        assertEquals("rotateModel", turned.getString("type"))
        assertEquals(30.0, turned.getDouble("aboutUp"), 0.0)
        assertEquals(-5.0, turned.getDouble("aboutRight"), 0.0)
        val seen = SlidesWire.edit(SlideEdit.Objects(256, ObjectOp.SetView(4, listOf(0.0, 90.0, 0.0)))).getJSONObject("op")
        assertEquals("setView", seen.getString("type"))
        assertEquals("[0,90,0]", seen.getJSONArray("turns").toString())

        val info = SlidesWire.modelInfo(SlidesWire.answer("""{"ok":true,"turns":[10,20,30],"animations":[{"name":"walk","ms":1250.0}]}"""))
        assertEquals(listOf(10.0, 20.0, 30.0), info.turns)
        assertEquals(listOf(ModelAnimation("walk", 1250.0)), info.animations)

        val look = SlidesWire.modelLook(JSONObject(), ModelLook(drag = 1.0 to 2.0, animation = 0, ms = 40.0, moving = true))
        assertEquals("[1,2]", look.getJSONArray("drag").toString())
        assertEquals(0, look.getInt("animation"))
        assertEquals(40.0, look.getDouble("ms"), 0.0)
        assertEquals(true, look.getBoolean("moving"))
        assertEquals(false, SlidesWire.modelLook(JSONObject(), ModelLook()).has("drag"))

        val shot = SlidesWire.modelShot(
            SlidesWire.answer("""{"ok":true,"width":30,"height":60,"left":0,"top":0,"backend":{"gpu":false},"size":[20.0,40.0],"turns":[0,0,0]}"""),
        )
        assertEquals(30, shot.picture.width)
        assertEquals(20f, shot.width, 0f)
        assertEquals(40f, shot.height, 0f)
    }

    @Test
    fun the_look_of_text_and_paragraphs_is_written_as_the_engine_reads_it() {
        val style = SlidesWire.runChange(
            RunChange(
                typeface = "Arial",
                highlight = TextHighlight.Of("FFFF00"),
                baseline = 30.0,
                caps = TextCaps.ALL,
                spacing = -1.0,
            ),
        )
        assertEquals("Arial", style.getString("typeface"))
        assertEquals("FFFF00", style.getJSONObject("highlight").getString("rgb"))
        assertEquals(30.0, style.getDouble("baseline"), 0.0)
        assertEquals("all", style.getString("caps"))
        assertEquals(-1.0, style.getDouble("spacing"), 0.0)
        assertEquals("none", SlidesWire.runChange(RunChange(highlight = TextHighlight.None)).getString("highlight"))
        val target = Target(256, 2)
        val edit = SlidesWire.edit(
            SlideEdit.Paragraph(
                target,
                Position(0, 0),
                Position(0, 4),
                ParagraphChange(rtl = true, line = Spacing.Percent(150.0), before = Spacing.Points(6.0), after = Spacing.Points(12.0)),
            ),
        )
        assertEquals("setParagraphStyle", edit.getString("type"))
        val change = edit.getJSONObject("change")
        assertEquals(true, change.getBoolean("rtl"))
        assertEquals(150.0, change.getJSONObject("line").getDouble("percent"), 0.0)
        assertEquals(6.0, change.getJSONObject("before").getDouble("points"), 0.0)
        assertEquals(12.0, change.getJSONObject("after").getDouble("points"), 0.0)
    }

    @Test
    fun a_change_to_a_clip_is_written_as_the_engine_reads_it() {
        val op = SlidesWire.edit(
            SlideEdit.Objects(
                256,
                ObjectOp.SetMedia(4, MediaChange(trim = 1000.0 to 0.0, volume = 0.5, start = ClipStart.WHEN_CLICKED, loop = true)),
            ),
        ).getJSONObject("op")
        assertEquals("setMedia", op.getString("type"))
        val change = op.getJSONObject("change")
        assertEquals(1000.0, change.getJSONArray("trim").getDouble(0), 0.0)
        assertEquals(0.5, change.getDouble("volume"), 0.0)
        assertEquals("whenClicked", change.getString("start"))
        assertEquals(true, change.getBoolean("loop"))
        assertEquals(false, change.has("mute"))
    }

    @Test
    fun triggers_and_paragraph_effects_are_written_as_the_engine_reads_them() {
        val add = TimingWire.op(TimingOp.Add(4, "entrance", "fade", byParagraph = true))
        assertEquals(true, add.getBoolean("byParagraph"))
        assertEquals(9, TimingWire.op(TimingOp.Trigger(1, 9)).getInt("trigger"))
        assertTrue(TimingWire.op(TimingOp.Trigger(1, null)).isNull("trigger"))
    }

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
                "backend":{"gpu":false,"reason":"AfterCrash","detail":"d"},"protected":false,"converted":false,"notCarried":[]}""",
            ),
        )
        assertEquals(listOf(SlideRef(256, "Start", true)), opened.slides)
        assertEquals(listOf(ReplacedFont("Aptos", "Carlito")), opened.replacedFonts)
        assertEquals(listOf(Problem(null, "x")), opened.problems)
        assertEquals(Backend(gpu = false, reason = "AfterCrash", detail = "d"), opened.backend)
    }

    @Test
    fun an_old_protected_presentation_says_so_and_what_it_did_not_carry() {
        val opened = SlidesWire.opened(
            JSONObject(
                """{"ok":true,"handle":1,"slides":[],"width":960.0,"height":540.0,"readOnly":false,"replacedFonts":[],
                "problems":[],"backend":{"gpu":true},"protected":true,"converted":true,
                "notCarried":[{"slide":257,"what":"a sound"},{"slide":null,"what":"a macro"}]}""",
            ),
        )
        assertTrue(opened.protected)
        assertTrue(opened.converted)
        assertEquals(listOf(Problem(257, "a sound"), Problem(null, "a macro")), opened.notCarried)
        assertEquals(Protection(false, true), SlidesWire.protection(JSONObject("""{"protected":false,"modified":true}""")))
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

    @Test
    fun a_look_over_a_selection_reads_its_letter_and_paragraph_settings() {
        val style = SlidesWire.style(
            JSONObject(
                """{"bold":"off","italic":"off","underline":"off","size":18,"align":null,"highlight":{"rgb":"FFFF00"},
                   "caps":"small","spacing":1,"rtl":"on","line":{"percent":150},"before":{"points":6},"after":null}""",
            ),
        )
        assertEquals(TextHighlight.Of("FFFF00"), style.highlight)
        assertEquals(TextCaps.SMALL, style.caps)
        assertEquals(1.0, style.spacing!!, 0.0)
        assertEquals(Toggle.ON, style.rtl)
        assertEquals(Spacing.Percent(150.0), style.line)
        assertEquals(Spacing.Points(6.0), style.before)
        assertEquals(null, style.after)
        val none = SlidesWire.style(JSONObject("""{"bold":"off","italic":"off","underline":"off","size":null,"highlight":"none"}"""))
        assertEquals(TextHighlight.None, none.highlight)
    }

    @Test
    fun a_slides_controls_are_read_with_windows_colours() {
        val slide = SlidesWire.layers(
            JSONObject(
                """{"background":null,"layers":[],"replacedFonts":[],"problems":[],"controls":[{"shape":5,"name":"TextBox1",
                   "kind":"textBox","caption":"","text":"a\r\nb","foreColour":2147483656,"backColour":255,"opaque":true,
                   "wraps":true,"multiLine":true,"bounds":{"x":40,"y":120,"width":200,"height":40,"rotation":0,
                   "flipHorizontal":false,"flipVertical":false},"align":"centre",
                   "font":{"name":"Arial","size":14,"bold":true,"italic":false,"underline":false}}]}""",
            ),
        )
        val box = slide.controls.single()
        assertEquals(ControlKind.TEXT_BOX, box.kind)
        assertEquals("a\r\nb", box.text)
        // The window text colour is black, and 0x0000FF is stored blue, green, red: red.
        assertEquals(0xFF000000.toInt(), box.foreColour)
        assertEquals(0xFFFF0000.toInt(), box.backColour)
        assertEquals(Box(40f, 120f, 200f, 40f), box.box)
        assertEquals(ControlAlign.CENTRE, box.align)
        assertEquals(ControlFont("Arial", 14f, bold = true, italic = false, underline = false), box.font)
    }
}

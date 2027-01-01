// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.InkPoint
import dev.kern.slidesbridge.ObjectOp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which pointers draw, and what a finished stroke asks of the engine. */
class SlideInkTest {

    private val made = mutableListOf<ObjectOp>()
    private val ink = SlideInk { made += it }.also { it.start() }

    @Test
    fun a_palm_touch_does_not_draw_when_a_pen_is_used() {
        assertTrue(ink.down(1, InkPointer.PEN, 10f, 10f, 0.5f))
        assertFalse(ink.down(2, InkPointer.FINGER, 90f, 90f, 1f))
        assertFalse(ink.move(2, 95f, 95f, 1f))
        assertTrue(ink.move(1, 20f, 10f, 0.75f))
        assertFalse(ink.up(2))
        assertTrue(ink.up(1))
        assertFalse(ink.down(3, InkPointer.FINGER, 50f, 50f, 1f))
        val stroke = made.single() as ObjectOp.AddStroke
        assertEquals(listOf(InkPoint(10f, 10f, 0.5f), InkPoint(20f, 10f, 0.75f)), stroke.points)
    }

    @Test
    fun a_pen_takes_over_from_a_resting_hand() {
        assertTrue(ink.down(1, InkPointer.FINGER, 90f, 90f, 1f))
        assertTrue(ink.down(2, InkPointer.PEN, 10f, 10f, 0.5f))
        assertFalse(ink.up(1))
        ink.up(2)
        assertEquals(listOf(InkPoint(10f, 10f, 0.5f)), (made.single() as ObjectOp.AddStroke).points)
    }

    @Test
    fun a_second_finger_gives_up_the_stroke_so_the_two_can_pinch() {
        ink.down(1, InkPointer.FINGER, 10f, 10f, 1f)
        assertFalse(ink.down(2, InkPointer.FINGER, 50f, 50f, 1f))
        assertFalse(ink.up(1))
        assertTrue(made.isEmpty())
    }

    @Test
    fun a_finger_draws_without_pressure_and_the_pen_end_erases() {
        ink.use(InkTool.HIGHLIGHTER)
        ink.down(1, InkPointer.FINGER, 1f, 2f, 1f)
        ink.up(1)
        val highlight = made.single() as ObjectOp.AddStroke
        assertEquals(true to listOf(InkPoint(1f, 2f)), highlight.highlighter to highlight.points)
        ink.down(2, InkPointer.PEN_ERASER, 3f, 4f, 1f)
        ink.up(2)
        assertEquals(listOf(3f to 4f), (made.last() as ObjectOp.EraseStroke).path)
    }
}

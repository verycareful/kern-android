// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Turned and mirrored objects: where their points are on the slide, and which part of them is on screen. */
class SlideGeometryTest {

    private fun layer(rotation: Float = 0f, flipHorizontal: Boolean = false) = LayerInfo(
        1, LayerOrigin.SLIDE, 1, 1, Box(100f, 100f, 200f, 100f), Box(100f, 100f, 200f, 100f),
        rotation, flipHorizontal, false, "shape", "", "",
    )

    @Test
    fun a_quarter_turn_about_the_middle_stands_the_box_up() {
        // Turned clockwise about (200, 150), the left middle goes to the top.
        val (x, y) = layer(rotation = 90f).turned(100f, 150f)
        assertEquals(200f, x, 0.001f)
        assertEquals(50f, y, 0.001f)
        assertTrue(layer(rotation = 90f).holds(200f, 60f))
        assertFalse(layer(rotation = 90f).holds(110f, 150f))
    }

    @Test
    fun turning_and_mirroring_are_undone() {
        val turned = layer(rotation = 30f, flipHorizontal = true)
        val (x, y) = turned.turned(120f, 130f)
        val (back, down) = turned.unturned(x, y)
        assertEquals(120f, back, 0.001f)
        assertEquals(130f, down, 0.001f)
    }

    @Test
    fun only_what_shows_is_painted_sharp() {
        assertEquals(Box(100f, 100f, 50f, 100f), layer().visiblePart(Box(0f, 0f, 150f, 540f)))
        assertNull(layer().visiblePart(Box(400f, 0f, 100f, 100f)))
    }

    @Test
    fun a_picture_is_never_painted_past_what_the_screen_can_hold() {
        val whole = Box(0f, 0f, 960f, 540f)
        val scale = paintingScale(20.0, whole)
        assertTrue(960 * scale * 540 * scale <= 4_000_000.0 + 1)
        assertTrue(960 * scale <= 4096.0)
        assertEquals(1.0, paintingScale(1.0, whole), 0.0)
    }

    @Test
    fun memory_follows_the_class_of_the_device() {
        assertEquals(SlideMemory(256L shl 20, 128L shl 20, 128L shl 20), SlideMemory.of(256, lowRam = false))
        assertEquals(SlideMemory(48L shl 20, 24L shl 20, 24L shl 20), SlideMemory.of(96, lowRam = true))
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Guide
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a dragged box ends up: sizing keeps the far side still, turning snaps, moving lines up with guides. */
class ObjectGeometryTest {

    private val box = Box(100f, 100f, 200f, 100f)

    private fun assertBox(expected: Box, got: Box) {
        assertEquals(expected.x, got.x, 0.01f)
        assertEquals(expected.y, got.y, 0.01f)
        assertEquals(expected.width, got.width, 0.01f)
        assertEquals(expected.height, got.height, 0.01f)
    }

    @Test
    fun a_corner_dragged_leaves_the_opposite_corner_where_it_was() {
        assertBox(Box(100f, 100f, 300f, 150f), resized(box, 0f, BoxHandle(1, 1), 400f, 250f, false, 4f))
        assertBox(Box(50f, 80f, 250f, 120f), resized(box, 0f, BoxHandle(-1, -1), 50f, 80f, false, 4f))
    }

    @Test
    fun a_side_dragged_changes_one_way_only() {
        assertBox(Box(100f, 100f, 250f, 100f), resized(box, 0f, BoxHandle(1, 0), 350f, 999f, false, 4f))
    }

    @Test
    fun a_box_is_never_dragged_past_its_far_side() {
        assertBox(Box(100f, 100f, 4f, 100f), resized(box, 0f, BoxHandle(1, 0), 0f, 150f, false, 4f))
    }

    @Test
    fun a_picture_keeps_its_proportions_at_a_corner() {
        assertBox(Box(100f, 100f, 400f, 200f), resized(box, 0f, BoxHandle(1, 1), 500f, 180f, true, 4f))
    }

    @Test
    fun a_turned_box_is_sized_along_its_own_sides() {
        // Turned a quarter, the box's width runs down the slide, from 50 to 250 at x = 200.
        val got = resized(box, 90f, BoxHandle(1, 0), 200f, 350f, false, 4f)
        assertEquals(300f, got.width, 0.01f)
        assertEquals(100f, got.height, 0.01f)
        assertEquals(200f, got.centreX, 0.01f)
        assertEquals(200f, got.centreY, 0.01f)
    }

    @Test
    fun a_turn_near_a_step_snaps_to_it() {
        val by = turned(0f, 0f to 0f, 1f to 0f, 1f to 0.99f)
        assertEquals(45f, by, 0.001f)
    }

    @Test
    fun a_move_takes_the_nearest_guide_on_each_axis_within_reach() {
        val guides = listOf(Guide(true, 500f), Guide(false, 250f), Guide(true, 301f))
        val snapped = snap(box, 0f, 52f, guides, 3f)
        assertEquals(1f, snapped.dx, 0.01f)
        assertEquals(50f, snapped.dy, 0.01f)
        assertEquals(listOf(Guide(true, 301f), Guide(false, 250f)), snapped.lines)
    }
}

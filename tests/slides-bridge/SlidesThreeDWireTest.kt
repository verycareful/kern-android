// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A shape's 3-D settings, written and read as kernkraft-slides-engine has them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesThreeDWireTest {

    private fun change(change: ThreeDChange) =
        SlidesWire.edit(SlideEdit.Objects(256, ObjectOp.SetThreeD(listOf(4), change))).getJSONObject("op")

    @Test
    fun a_change_names_only_what_it_changes() {
        val set = change(
            ThreeDChange.Set(
                bevel = BevelChange.Preset("softRound", 6.0, 3.0),
                depth = 10.0,
                depthColour = DepthColour.Of(ColourRef.Rgb("FF0000")),
                material = "metal",
                camera = CameraChange("perspectiveFront", listOf(1.0, 2.0, 3.0), 30.0),
                light = "balanced",
            ),
        )
        assertEquals("setThreeD", set.getString("type"))
        assertEquals(4, set.getJSONArray("shapes").getInt(0))
        val made = set.getJSONObject("change")
        assertEquals("set", made.getString("type"))
        assertEquals("softRound", made.getJSONObject("bevel").getString("preset"))
        assertEquals(3.0, made.getJSONObject("bevel").getDouble("height"), 0.0)
        assertEquals("colour", made.getJSONObject("depthColour").getString("type"))
        assertEquals("FF0000", made.getJSONObject("depthColour").getJSONObject("colour").getString("rgb"))
        assertEquals("[1,2,3]", made.getJSONObject("camera").getJSONArray("rotation").toString())
        assertEquals(30.0, made.getJSONObject("camera").getDouble("fieldOfView"), 0.0)

        val only = change(ThreeDChange.Set(depth = 0.0)).getJSONObject("change")
        assertEquals(setOf("type", "depth"), only.keys().asSequence().toSet())
        assertEquals("""{"type":"clear"}""", change(ThreeDChange.Clear).getJSONObject("change").toString())
        assertEquals("""{"type":"none"}""", change(ThreeDChange.Set(bevel = BevelChange.None)).getJSONObject("change").getJSONObject("bevel").toString())
        assertEquals("""{"type":"automatic"}""", change(ThreeDChange.Set(depthColour = DepthColour.Automatic)).getJSONObject("change").getJSONObject("depthColour").toString())
    }

    private fun details(threeD: String) = SlidesWire.details(
        SlidesWire.answer(
            """{"ok":true,"shape":4,"kind":"shape","name":"Box","handles":[],"threeD":$threeD}""",
        ),
    ).threeD

    @Test
    fun a_shapes_settings_are_read_as_the_file_says_them() {
        assertNull(details("null"))
        val found = details(
            """{"own":true,"bevel":{"preset":"circle","width":6,"height":6},"depth":10,
               "depthColour":{"rgb":255,"theme":"accent1","transparency":0},"material":"matte",
               "camera":{"preset":"isometricTopUp","rotation":null,"fieldOfView":null},"light":null}""",
        )!!
        assertEquals(BevelChange.Preset("circle", 6.0, 6.0), found.bevel)
        assertEquals(10.0, found.depth, 0.0)
        assertEquals("accent1", found.depthColour?.theme)
        assertEquals(CameraChange("isometricTopUp"), found.camera)
        assertNull(found.light)
    }
}

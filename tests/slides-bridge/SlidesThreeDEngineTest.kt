// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A shape's 3-D settings made and read by the engine itself. Skipped like [KernkraftDeckEngineTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesThreeDEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun a_shape_is_given_3d_saved_with_it_and_made_flat_again() {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File("tests/slides-bridge/macros.pptm").copyTo(temp.newFile("deck.pptm"), overwrite = true)
        KernkraftDeck.open(file.path, "dd/MM/yyyy").use { deck ->
            val slide = deck.opened.slides.first().id
            fun threeD() = deck.details(slide, 2).threeD
            fun set(change: ThreeDChange) = deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.SetThreeD(listOf(2), change))))
            assertNull(threeD())
            set(
                ThreeDChange.Set(
                    bevel = BevelChange.Preset("softRound", 6.0, 3.0),
                    depth = 25.0,
                    depthColour = DepthColour.Of(ColourRef.Rgb("FF0000")),
                    material = "metal",
                    camera = CameraChange("perspectiveFront", listOf(10.0, 20.0, 0.0), 45.0),
                    light = "twoPt",
                ),
            )
            val made = threeD()!!
            assertEquals(BevelChange.Preset("softRound", 6.0, 3.0), made.bevel)
            assertEquals(25.0, made.depth, 0.01)
            assertEquals(0xFF0000, made.depthColour?.rgb)
            assertEquals("metal", made.material)
            assertEquals(CameraChange("perspectiveFront", listOf(10.0, 20.0, 0.0), 45.0), made.camera)
            assertEquals("twoPt", made.light)
            set(ThreeDChange.Set(bevel = BevelChange.None))
            assertNull(threeD()!!.bevel)
            assertEquals(25.0, threeD()!!.depth, 0.01)
            set(ThreeDChange.Clear)
            assertNull(threeD())
            deck.undo()
            assertEquals("metal", threeD()!!.material)
        }
    }
}

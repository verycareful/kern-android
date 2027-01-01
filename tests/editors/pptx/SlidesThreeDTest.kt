// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.slidesbridge.BevelChange
import dev.kern.slidesbridge.CameraChange
import dev.kern.slidesbridge.ColourRef
import dev.kern.slidesbridge.DepthColour
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.ThreeDChange
import dev.kern.slidesbridge.ThreeDDetails
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The 3-D controls of a selected shape: bevel, depth, material, light and how it is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesThreeDTest {

    private val temp = TemporaryFolder()

    @get:Rule(order = 0)
    val files = temp

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var deck: FakeSlidesDeck

    private fun text(id: Int) = app.getString(id)

    private fun shown(threeD: ThreeDDetails?) {
        val vm = SlidesEditorViewModel(
            app,
            { file: File, _: String? -> FakeSlidesDeck(file).also { deck = it; it.threeD = threeD } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(temp.newFile("talk.pptx")).toString())
        shadowOf(Looper.getMainLooper()).idle()
        vm.objects.select(listOf(TEXT_SHAPE))
        compose.setContent { KernTheme { ThreeDSheet(vm) {} } }
        compose.waitForIdle()
    }

    private fun press(label: String) {
        compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun slide(label: String, to: Float) {
        compose.onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
        compose.waitForIdle()
    }

    private fun made(): ThreeDChange {
        val op = (deck.edits.last().single() as SlideEdit.Objects).op as ObjectOp.SetThreeD
        assertEquals(listOf(TEXT_SHAPE), op.shapes)
        return op.change
    }

    private val turned = ThreeDDetails(
        own = true,
        bevel = BevelChange.Preset("circle", 6.0, 6.0),
        depth = 10.0,
        depthColour = null,
        material = "matte",
        camera = CameraChange("perspectiveFront", listOf(10.0, 20.0, 0.0), 45.0),
        light = "threePt",
    )

    @Test
    fun a_flat_shape_is_given_a_bevel_and_a_depth() {
        shown(null)
        press(text(R.string.slides_bevel_circle))
        assertEquals(ThreeDChange.Set(bevel = BevelChange.Preset("circle", 6.0, 6.0)), made())
        press(app.getString(R.string.slides_points, "25"))
        assertEquals(ThreeDChange.Set(depth = 25.0), made())
    }

    @Test
    fun the_bevel_size_keeps_its_preset_and_the_other_side() {
        shown(turned)
        compose.onNodeWithText(text(R.string.slides_bevel_width)).assertIsDisplayed()
        compose.onAllNodesWithTextAndPress(app.getString(R.string.slides_points, "12"), 0)
        assertEquals(ThreeDChange.Set(bevel = BevelChange.Preset("circle", 12.0, 6.0)), made())
        press(text(R.string.slides_bevel_none))
        assertEquals(ThreeDChange.Set(bevel = BevelChange.None), made())
    }

    @Test
    fun material_light_and_wall_colour_are_named_to_the_engine() {
        shown(turned)
        press(text(R.string.slides_material_warm_matte))
        assertEquals(ThreeDChange.Set(material = "warmMatte"), made())
        press(text(R.string.slides_light_two_pt))
        assertEquals(ThreeDChange.Set(light = "twoPt"), made())
        press(text(R.string.slides_automatic))
        assertEquals(ThreeDChange.Set(depthColour = DepthColour.Automatic), made())
    }

    @Test
    fun a_view_is_chosen_turned_and_given_perspective() {
        shown(turned)
        press(text(R.string.slides_view_isometric_top_up))
        assertEquals(ThreeDChange.Set(camera = CameraChange("isometricTopUp")), made())
        // X turns about the vertical: the engine's longitude.
        slide(text(R.string.slides_rotate_x), 90f)
        assertEquals(ThreeDChange.Set(camera = CameraChange("perspectiveFront", listOf(10.0, 90.0, 0.0), 45.0)), made())
        slide(text(R.string.slides_field_of_view), 60f)
        assertEquals(ThreeDChange.Set(camera = CameraChange("perspectiveFront", listOf(10.0, 20.0, 0.0), 60.0)), made())
    }

    @Test
    fun a_turned_preset_is_turned_by_hand_only_from_flat_when_asked() {
        shown(turned.copy(camera = CameraChange("isometricTopUp")))
        compose.onNodeWithContentDescription(text(R.string.slides_rotate_x)).assertDoesNotExist()
        press(text(R.string.slides_turn_by_hand))
        assertEquals(ThreeDChange.Set(camera = CameraChange("isometricTopUp", listOf(0.0, 0.0, 0.0))), made())
    }

    @Test
    fun three_d_is_taken_away_whole() {
        shown(turned)
        press(text(R.string.slides_remove_3d))
        assertEquals(ThreeDChange.Clear, made())
    }

    @Suppress("SameParameterValue")
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextAndPress(label: String, index: Int) {
        onAllNodes(androidx.compose.ui.test.hasText(label))[index].performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }
}

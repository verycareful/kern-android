// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.BevelChange
import dev.kern.slidesbridge.CameraChange
import dev.kern.slidesbridge.ColourRef
import dev.kern.slidesbridge.DepthColour
import dev.kern.slidesbridge.ThreeDChange
import kotlin.math.roundToInt

/** PowerPoint's bevels, in its order. */
private val BEVELS = listOf(
    "circle" to R.string.slides_bevel_circle,
    "relaxedInset" to R.string.slides_bevel_relaxed_inset,
    "cross" to R.string.slides_bevel_cross,
    "coolSlant" to R.string.slides_bevel_cool_slant,
    "angle" to R.string.slides_bevel_angle,
    "softRound" to R.string.slides_bevel_soft_round,
    "convex" to R.string.slides_bevel_convex,
    "slope" to R.string.slides_bevel_slope,
    "divot" to R.string.slides_bevel_divot,
    "riblet" to R.string.slides_bevel_riblet,
    "hardEdge" to R.string.slides_bevel_hard_edge,
    "artDeco" to R.string.slides_bevel_art_deco,
)

/** A new bevel's width and height in points, PowerPoint's own. */
private const val BEVEL_SIZE = 6.0
private val BEVEL_SIZES = listOf(3.0, 6.0, 9.0, 12.0, 18.0)
private val DEPTHS = listOf(0.0, 3.0, 6.0, 10.0, 25.0, 50.0, 100.0)

private val MATERIALS = listOf(
    "matte" to R.string.slides_material_matte,
    "warmMatte" to R.string.slides_material_warm_matte,
    "plastic" to R.string.slides_material_plastic,
    "metal" to R.string.slides_material_metal,
    "softmetal" to R.string.slides_material_softmetal,
    "softEdge" to R.string.slides_material_soft_edge,
    "flat" to R.string.slides_material_flat,
    "dkEdge" to R.string.slides_material_dk_edge,
    "powder" to R.string.slides_material_powder,
    "translucentPowder" to R.string.slides_material_translucent_powder,
    "clear" to R.string.slides_material_clear,
)

private val LIGHTS = listOf(
    "threePt" to R.string.slides_light_three_pt,
    "balanced" to R.string.slides_light_balanced,
    "soft" to R.string.slides_light_soft,
    "harsh" to R.string.slides_light_harsh,
    "flood" to R.string.slides_light_flood,
    "contrasting" to R.string.slides_light_contrasting,
    "morning" to R.string.slides_light_morning,
    "sunrise" to R.string.slides_light_sunrise,
    "sunset" to R.string.slides_light_sunset,
    "chilly" to R.string.slides_light_chilly,
    "freezing" to R.string.slides_light_freezing,
    "flat" to R.string.slides_light_flat,
    "twoPt" to R.string.slides_light_two_pt,
    "glow" to R.string.slides_light_glow,
    "brightRoom" to R.string.slides_light_bright_room,
)

/** The views that face the shape straight on, so its turn by hand starts where it stands. */
private val FRONT_VIEWS = setOf("orthographicFront", "perspectiveFront")

private val VIEWS = listOf(
    "orthographicFront" to R.string.slides_view_orthographic_front,
    "perspectiveFront" to R.string.slides_view_perspective_front,
    "perspectiveLeft" to R.string.slides_view_perspective_left,
    "perspectiveRight" to R.string.slides_view_perspective_right,
    "perspectiveBelow" to R.string.slides_view_perspective_below,
    "perspectiveAbove" to R.string.slides_view_perspective_above,
    "perspectiveRelaxedModerately" to R.string.slides_view_perspective_relaxed_moderately,
    "perspectiveRelaxed" to R.string.slides_view_perspective_relaxed,
    "perspectiveContrastingLeftFacing" to R.string.slides_view_perspective_contrasting_left_facing,
    "perspectiveContrastingRightFacing" to R.string.slides_view_perspective_contrasting_right_facing,
    "perspectiveHeroicExtremeLeftFacing" to R.string.slides_view_perspective_heroic_extreme_left_facing,
    "perspectiveHeroicExtremeRightFacing" to R.string.slides_view_perspective_heroic_extreme_right_facing,
    "perspectiveHeroicLeftFacing" to R.string.slides_view_perspective_heroic_left_facing,
    "perspectiveHeroicRightFacing" to R.string.slides_view_perspective_heroic_right_facing,
    "perspectiveAboveLeftFacing" to R.string.slides_view_perspective_above_left_facing,
    "perspectiveAboveRightFacing" to R.string.slides_view_perspective_above_right_facing,
    "isometricTopUp" to R.string.slides_view_isometric_top_up,
    "isometricTopDown" to R.string.slides_view_isometric_top_down,
    "isometricBottomUp" to R.string.slides_view_isometric_bottom_up,
    "isometricBottomDown" to R.string.slides_view_isometric_bottom_down,
    "isometricLeftUp" to R.string.slides_view_isometric_left_up,
    "isometricLeftDown" to R.string.slides_view_isometric_left_down,
    "isometricRightUp" to R.string.slides_view_isometric_right_up,
    "isometricRightDown" to R.string.slides_view_isometric_right_down,
    "isometricOffAxis1Left" to R.string.slides_view_isometric_off_axis_1_left,
    "isometricOffAxis1Right" to R.string.slides_view_isometric_off_axis_1_right,
    "isometricOffAxis1Top" to R.string.slides_view_isometric_off_axis_1_top,
    "isometricOffAxis2Left" to R.string.slides_view_isometric_off_axis_2_left,
    "isometricOffAxis2Right" to R.string.slides_view_isometric_off_axis_2_right,
    "isometricOffAxis2Top" to R.string.slides_view_isometric_off_axis_2_top,
    "isometricOffAxis3Left" to R.string.slides_view_isometric_off_axis_3_left,
    "isometricOffAxis3Right" to R.string.slides_view_isometric_off_axis_3_right,
    "isometricOffAxis3Bottom" to R.string.slides_view_isometric_off_axis_3_bottom,
    "isometricOffAxis4Left" to R.string.slides_view_isometric_off_axis_4_left,
    "isometricOffAxis4Right" to R.string.slides_view_isometric_off_axis_4_right,
    "isometricOffAxis4Bottom" to R.string.slides_view_isometric_off_axis_4_bottom,
    "obliqueTopLeft" to R.string.slides_view_oblique_top_left,
    "obliqueTop" to R.string.slides_view_oblique_top,
    "obliqueTopRight" to R.string.slides_view_oblique_top_right,
    "obliqueLeft" to R.string.slides_view_oblique_left,
    "obliqueRight" to R.string.slides_view_oblique_right,
    "obliqueBottomLeft" to R.string.slides_view_oblique_bottom_left,
    "obliqueBottom" to R.string.slides_view_oblique_bottom,
    "obliqueBottomRight" to R.string.slides_view_oblique_bottom_right,
)

private const val WIDEST_FIELD = 120f
private const val USUAL_FIELD = 45f

@Composable
private fun names(presets: List<Pair<String, Int>>): List<String> = presets.map { stringResource(it.second) }

private fun at(presets: List<Pair<String, Int>>, wire: String?): Int = presets.indexOfFirst { it.first == wire }

@Composable
private fun points(values: List<Double>): List<String> =
    values.map { stringResource(R.string.slides_points, it.roundToInt().toString()) }

/** The bevel, depth, surface, light and view of the selected shapes, each change made at once. */
@Composable
internal fun ThreeDSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val now = vm.objects.details?.threeD
    fun change(change: ThreeDChange) = vm.objects.threeD(change)
    ScrollingSheet(stringResource(R.string.slides_3d), onDismiss) {
        val bevel = now?.bevel
        SheetLabel(stringResource(R.string.slides_bevel))
        Choices(listOf(stringResource(R.string.slides_bevel_none)) + names(BEVELS), bevel?.let { at(BEVELS, it.preset) + 1 } ?: 0) {
            val made = if (it == 0) {
                BevelChange.None
            } else {
                BevelChange.Preset(BEVELS[it - 1].first, bevel?.width ?: BEVEL_SIZE, bevel?.height ?: BEVEL_SIZE)
            }
            change(ThreeDChange.Set(bevel = made))
        }
        if (bevel != null) {
            SheetLabel(stringResource(R.string.slides_bevel_width))
            Choices(points(BEVEL_SIZES), BEVEL_SIZES.indexOf(bevel.width)) { change(ThreeDChange.Set(bevel = bevel.copy(width = BEVEL_SIZES[it]))) }
            SheetLabel(stringResource(R.string.slides_bevel_height))
            Choices(points(BEVEL_SIZES), BEVEL_SIZES.indexOf(bevel.height)) { change(ThreeDChange.Set(bevel = bevel.copy(height = BEVEL_SIZES[it]))) }
        }
        SheetLabel(stringResource(R.string.slides_depth))
        Choices(points(DEPTHS), DEPTHS.indexOf(now?.depth ?: 0.0)) { change(ThreeDChange.Set(depth = DEPTHS[it])) }
        SheetLabel(stringResource(R.string.slides_depth_colour))
        Swatches { change(ThreeDChange.Set(depthColour = DepthColour.Of(ColourRef.Rgb(it)))) }
        OptionRow(stringResource(R.string.slides_automatic), selected = now != null && now.depthColour == null) {
            change(ThreeDChange.Set(depthColour = DepthColour.Automatic))
        }
        SheetLabel(stringResource(R.string.slides_material))
        Choices(names(MATERIALS), at(MATERIALS, now?.material)) { change(ThreeDChange.Set(material = MATERIALS[it].first)) }
        SheetLabel(stringResource(R.string.slides_lighting))
        Choices(names(LIGHTS), at(LIGHTS, now?.light)) { change(ThreeDChange.Set(light = LIGHTS[it].first)) }
        ViewControls(now?.camera) { change(ThreeDChange.Set(camera = it)) }
        if (now != null) {
            SheetActionRow(KernIcons.Clear, stringResource(R.string.slides_remove_3d), { change(ThreeDChange.Clear) })
        }
    }
}

/**
 * The preset views, a turn about each axis and, for a perspective, its strength. A preset's own turn is not known
 * here, so a turned preset is turned by hand only from flat, when asked.
 */
@Composable
private fun ViewControls(camera: CameraChange?, onChange: (CameraChange) -> Unit) {
    val preset = camera?.preset ?: VIEWS.first().first
    val field = camera?.fieldOfView
    SheetLabel(stringResource(R.string.slides_view_3d))
    Choices(names(VIEWS), at(VIEWS, camera?.preset)) { onChange(CameraChange(VIEWS[it].first)) }
    val turn = camera?.rotation ?: listOf(0.0, 0.0, 0.0).takeIf { preset in FRONT_VIEWS }
    if (turn == null) {
        OptionRow(stringResource(R.string.slides_turn_by_hand), selected = false) {
            onChange(CameraChange(preset, listOf(0.0, 0.0, 0.0), field))
        }
    } else {
        // The file holds latitude, longitude and revolution: PowerPoint's Y, X and Z.
        listOf(1 to R.string.slides_rotate_x, 0 to R.string.slides_rotate_y, 2 to R.string.slides_rotate_z).forEach { (axis, label) ->
            AngleSlider(stringResource(label), turn[axis].toFloat(), 0f..359f) { degrees ->
                onChange(CameraChange(preset, turn.toMutableList().also { it[axis] = degrees }, field))
            }
        }
    }
    if (preset.startsWith("perspective")) {
        AngleSlider(stringResource(R.string.slides_field_of_view), field?.toFloat() ?: USUAL_FIELD, 1f..WIDEST_FIELD) {
            onChange(CameraChange(preset, camera?.rotation, it))
        }
    }
}

/** A slider of whole degrees, which sends its value once the finger lifts. */
@Composable
private fun AngleSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Double) -> Unit) {
    var shown by remember(value) { mutableFloatStateOf(value) }
    SheetLabel("$label ${shown.roundToInt()}\u00B0")
    Slider(
        value = shown,
        onValueChange = { shown = it },
        onValueChangeFinished = { onDone(shown.roundToInt().toDouble()) },
        valueRange = range,
        modifier = Modifier.padding(horizontal = 22.dp).semantics { contentDescription = label },
    )
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Guide
import dev.kern.slidesbridge.LayerInfo
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** A handle on an object's box: -1, 0 or 1 across and down from its middle. */
data class BoxHandle(val x: Int, val y: Int) {
    val corner: Boolean get() = x != 0 && y != 0

    companion object {
        val ALL = listOf(
            BoxHandle(-1, -1), BoxHandle(0, -1), BoxHandle(1, -1), BoxHandle(-1, 0),
            BoxHandle(1, 0), BoxHandle(-1, 1), BoxHandle(0, 1), BoxHandle(1, 1),
        )
    }
}

/** Objects turn in steps of this many degrees when the finger is within [ROTATE_SNAP] of one. */
private const val ROTATE_STEP = 15f
private const val ROTATE_SNAP = 4f

/** The point [dx], [dy] turned [degrees] clockwise about the origin, in the slide's y-down space. */
internal fun turn(dx: Float, dy: Float, degrees: Float): Pair<Float, Float> {
    val radians = Math.toRadians(degrees.toDouble())
    val cos = cos(radians).toFloat()
    val sin = sin(radians).toFloat()
    return (dx * cos - dy * sin) to (dx * sin + dy * cos)
}

internal val Box.centreX: Float get() = x + width / 2
internal val Box.centreY: Float get() = y + height / 2

/** Where [handle] stands on the slide. */
fun LayerInfo.handlePoint(handle: BoxHandle): Pair<Float, Float> {
    val (dx, dy) = turn(handle.x * rect.width / 2, handle.y * rect.height / 2, rotation)
    return (rect.centreX + dx) to (rect.centreY + dy)
}

/**
 * The box [box], turned [rotation], after [handle] is dragged to the slide point [x], [y]: the opposite side stays where
 * it is on the slide. With [keepAspect], a corner keeps the box's proportions; no side gets shorter than [least].
 */
fun resized(box: Box, rotation: Float, handle: BoxHandle, x: Float, y: Float, keepAspect: Boolean, least: Float): Box {
    val (ox, oy) = turn(-handle.x * box.width / 2, -handle.y * box.height / 2, rotation)
    val fixedX = box.centreX + ox
    val fixedY = box.centreY + oy
    val (dx, dy) = turn(x - fixedX, y - fixedY, -rotation)
    var width = if (handle.x == 0) box.width else max(least, handle.x * dx)
    var height = if (handle.y == 0) box.height else max(least, handle.y * dy)
    if (keepAspect && handle.corner && box.width > 0 && box.height > 0) {
        val by = max(width / box.width, height / box.height)
        width = box.width * by
        height = box.height * by
    }
    val (cx, cy) = turn(handle.x * width / 2, handle.y * height / 2, rotation)
    val left = fixedX + cx - width / 2
    val top = fixedY + cy - height / 2
    return Box(left, top, width, height)
}

/** How far to turn an object so that a finger that went down at [from] and is at [to] turns it about [centre]. */
fun turned(rotation: Float, centre: Pair<Float, Float>, from: Pair<Float, Float>, to: Pair<Float, Float>): Float {
    fun angle(p: Pair<Float, Float>) = Math.toDegrees(atan2((p.second - centre.second).toDouble(), (p.first - centre.first).toDouble()))
    var result = rotation + (angle(to) - angle(from)).toFloat()
    val nearest = (result / ROTATE_STEP).roundToInt() * ROTATE_STEP
    if (abs(result - nearest) <= ROTATE_SNAP) result = nearest
    return result - rotation
}

/** A move snapped to the guides, and the guides it snapped to. */
data class Snapped(val dx: Float, val dy: Float, val lines: List<Guide>)

/** Moves [box] by [dx], [dy], then lines its edges or middle up with a guide within [reach]. */
fun snap(box: Box, dx: Float, dy: Float, guides: List<Guide>, reach: Float): Snapped {
    fun nearest(vertical: Boolean, points: List<Float>): Pair<Float, Guide>? = guides
        .filter { it.vertical == vertical }
        .flatMap { guide -> points.map { guide.at - it to guide } }
        .filter { abs(it.first) <= reach }
        .minByOrNull { abs(it.first) }
    val left = box.x + dx
    val top = box.y + dy
    val across = nearest(true, listOf(left, left + box.width / 2, left + box.width))
    val down = nearest(false, listOf(top, top + box.height / 2, top + box.height))
    return Snapped(
        dx + (across?.first ?: 0f),
        dy + (down?.first ?: 0f),
        listOfNotNull(across?.second, down?.second),
    )
}

/** Whether the slide point is on the layer's box, taken [slack] points wider each way, so thin lines can be touched. */
fun LayerInfo.near(x: Float, y: Float, slack: Float): Boolean {
    val (lx, ly) = unturned(x, y)
    return lx >= rect.x - slack && lx <= rect.x + rect.width + slack &&
        ly >= rect.y - slack && ly <= rect.y + rect.height + slack
}

/** The smallest box round the objects, as they are placed before turning. */
fun union(boxes: List<Box>): Box? {
    if (boxes.isEmpty()) return null
    val left = boxes.minOf { it.x }
    val top = boxes.minOf { it.y }
    return Box(left, top, boxes.maxOf { it.x + it.width } - left, boxes.maxOf { it.y + it.height } - top)
}

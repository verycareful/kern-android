// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.LayerInfo
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where a layer's own points are on the slide: it is mirrored about the middle of its box and then turned, as the
 * engine draws a thumbnail.
 */
fun LayerInfo.turned(x: Float, y: Float): Pair<Float, Float> {
    val cx = rect.x + rect.width / 2
    val cy = rect.y + rect.height / 2
    val dx = (x - cx) * if (flipHorizontal) -1 else 1
    val dy = (y - cy) * if (flipVertical) -1 else 1
    val radians = Math.toRadians(rotation.toDouble())
    val cos = cos(radians).toFloat()
    val sin = sin(radians).toFloat()
    return (cx + dx * cos - dy * sin) to (cy + dx * sin + dy * cos)
}

/** The layer's own point under the slide point [x], [y]: [turned] undone. */
fun LayerInfo.unturned(x: Float, y: Float): Pair<Float, Float> {
    val cx = rect.x + rect.width / 2
    val cy = rect.y + rect.height / 2
    val radians = Math.toRadians(rotation.toDouble())
    val cos = cos(radians).toFloat()
    val sin = sin(radians).toFloat()
    val dx = (x - cx) * cos + (y - cy) * sin
    val dy = -(x - cx) * sin + (y - cy) * cos
    return (cx + if (flipHorizontal) -dx else dx) to (cy + if (flipVertical) -dy else dy)
}

/** Whether the slide point is on the layer's box, as it stands. */
fun LayerInfo.holds(x: Float, y: Float): Boolean {
    val (lx, ly) = unturned(x, y)
    return lx >= rect.x && lx <= rect.x + rect.width && ly >= rect.y && ly <= rect.y + rect.height
}

/** The part of the layer's own drawing that shows within [visible] on the slide, or null where none does. */
fun LayerInfo.visiblePart(visible: Box): Box? {
    val corners = listOf(
        unturned(visible.x, visible.y),
        unturned(visible.x + visible.width, visible.y),
        unturned(visible.x, visible.y + visible.height),
        unturned(visible.x + visible.width, visible.y + visible.height),
    )
    val left = maxOf(corners.minOf { it.first }, bounds.x)
    val top = maxOf(corners.minOf { it.second }, bounds.y)
    val right = minOf(corners.maxOf { it.first }, bounds.x + bounds.width)
    val bottom = minOf(corners.maxOf { it.second }, bounds.y + bounds.height)
    if (right <= left || bottom <= top) return null
    return Box(left, top, right - left, bottom - top)
}

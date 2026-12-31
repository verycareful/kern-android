// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawTransform
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import dev.kern.slidesbridge.LayerInfo

private val OUTLINE = 1.dp
private val KNOB_RADIUS = 6.dp
private val ROTATE_GAP = 32.dp

/** How far from a knob's middle a finger still takes hold of it. */
private val REACH = 20.dp

/** How near a guide, on screen, an object dragged is pulled to it. */
private val SNAP_REACH = 8.dp

private val ADJUST_COLOUR = Color(0xFFFFC107)

/** The knob in the middle of a 3-D model, which a finger drags to turn it, and how far a dp of drag turns it. */
private val TURN_KNOB_RADIUS = 14.dp
private const val DEGREES_PER_DP = 0.5f

/** The most of a model's shorter side the turn knob's touch takes, so a small model can still be moved. */
private const val TURN_REACH_SHARE = 0.3f

/** Where the slide stands on the screen: [origin] in pixels of the canvas and [scale] in pixels to the point. */
internal data class Placing(val origin: Offset, val scale: Float) {
    fun toSlide(at: Offset): Offset = (at - origin) / scale

    fun toScreen(x: Float, y: Float): Offset = origin + Offset(x * scale, y * scale)

    /** A point of [layer]'s own space on screen. */
    fun toScreen(layer: LayerInfo, x: Float, y: Float): Offset = layer.turned(x, y).let { toScreen(it.first, it.second) }

    fun toScreen(point: Pair<Float, Float>): Offset = toScreen(point.first, point.second)
}

/** The layer as the drag so far will leave it. */
internal fun LayerInfo.dragged(drag: ObjectDrag?): LayerInfo = when (drag) {
    is ObjectDrag.Move -> copy(rect = rect.copy(x = rect.x + drag.dx, y = rect.y + drag.dy))
    is ObjectDrag.Resize -> copy(rect = drag.to)
    is ObjectDrag.Rotate -> copy(rotation = rotation + drag.by)
    is ObjectDrag.Adjust, is ObjectDrag.Point, is ObjectDrag.End, null -> this
}

/**
 * Where to draw [layer]'s pictures, which were painted where it stood before the drag: moved, sized and turned as the
 * drag so far has it. Turning and mirroring are included, so the pictures are drawn as they were painted.
 */
internal fun DrawTransform.place(layer: LayerInfo, drag: ObjectDrag?) {
    val to = layer.dragged(drag)
    val old = Offset(layer.rect.centreX, layer.rect.centreY)
    val new = Offset(to.rect.centreX, to.rect.centreY)
    rotate(to.rotation, new)
    scale(if (layer.flipHorizontal) -1f else 1f, if (layer.flipVertical) -1f else 1f, new)
    translate(new.x - old.x, new.y - old.y)
    val across = if (layer.rect.width == 0f) 1f else to.rect.width / layer.rect.width
    val down = if (layer.rect.height == 0f) 1f else to.rect.height / layer.rect.height
    scale(across, down, old)
}

/**
 * The degrees a drag of [by] screen pixels turns a model, about the screen's vertical and then its horizontal, in the
 * model's own space: the drag is turned and mirrored back as its shape is turned and mirrored.
 */
internal fun modelTurn(layer: LayerInfo, by: Offset, density: Float): Pair<Double, Double> {
    val (x, y) = turn(by.x, by.y, -layer.rotation)
    val across = if (layer.flipHorizontal) -x else x
    val down = if (layer.flipVertical) -y else y
    val perPixel = DEGREES_PER_DP / density
    return (across * perPixel).toDouble() to (down * perPixel).toDouble()
}

/** Two crossed ovals in a disc: the sign of turning in space. */
private fun DrawScope.drawTurnKnob(at: Offset, accent: Color) {
    val radius = TURN_KNOB_RADIUS.toPx()
    val line = Stroke(OUTLINE.toPx() * 2)
    drawCircle(Color.White, radius, at)
    drawCircle(accent, radius, at, style = Stroke(OUTLINE.toPx()))
    val long = radius * 1.4f
    val short = radius * 0.6f
    drawOval(accent, at - Offset(long / 2, short / 2), Size(long, short), style = line)
    drawOval(accent, at - Offset(short / 2, long / 2), Size(short, long), style = line)
}

private fun DrawScope.rotateKnob(placing: Placing, layer: LayerInfo): Offset {
    val (dx, dy) = turn(0f, -layer.rect.height / 2 - ROTATE_GAP.toPx() / placing.scale, layer.rotation)
    return placing.toScreen(layer.rect.centreX + dx, layer.rect.centreY + dy)
}

private fun outline(placing: Placing, layer: LayerInfo) = Path().apply {
    val rect = layer.rect
    val corners = listOf(
        placing.toScreen(layer, rect.x, rect.y),
        placing.toScreen(layer, rect.x + rect.width, rect.y),
        placing.toScreen(layer, rect.x + rect.width, rect.y + rect.height),
        placing.toScreen(layer, rect.x, rect.y + rect.height),
    )
    moveTo(corners[0].x, corners[0].y)
    corners.drop(1).forEach { lineTo(it.x, it.y) }
    close()
}

/** The boxes of the selected objects, the knobs of one alone, and the guides a drag is held to. */
internal fun DrawScope.drawSelection(vm: SlidesEditorViewModel, placing: Placing, accent: Color) {
    val objects = vm.objects
    val drag = objects.drag
    for (layer in objects.selectedLayers) {
        drawPath(outline(placing, layer.dragged(drag)), accent, style = Stroke(OUTLINE.toPx()))
    }
    if (drag is ObjectDrag.Move) {
        val size = vm.opened ?: return
        val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        for (line in drag.lines) {
            val from = if (line.vertical) placing.toScreen(line.at, 0f) else placing.toScreen(0f, line.at)
            val to = if (line.vertical) placing.toScreen(line.at, size.height) else placing.toScreen(size.width, line.at)
            drawLine(accent, from, to, OUTLINE.toPx(), pathEffect = dashes)
        }
    }
    if (vm.readOnly) return
    val layer = objects.single?.dragged(drag) ?: return
    val radius = KNOB_RADIUS.toPx()
    if (objects.editingPoints) {
        objects.details?.takeIf { it.shape == layer.shape }?.points.orEmpty().forEachIndexed { index, point ->
            val moved = (drag as? ObjectDrag.Point)?.takeIf { it.index == index }
            val at = placing.toScreen(layer, layer.rect.x + (moved?.x ?: point.x), layer.rect.y + (moved?.y ?: point.y))
            val corner = Offset(at.x - radius, at.y - radius)
            drawRect(Color.White, corner, Size(radius * 2, radius * 2))
            drawRect(Color.Black, corner, Size(radius * 2, radius * 2), style = Stroke(OUTLINE.toPx()))
        }
        return
    }
    // A connector's ends stand in place of the handles that size a box.
    val ends = objects.details?.takeIf { it.shape == layer.shape }?.connector?.ends
    val top = placing.toScreen(layer.handlePoint(BoxHandle(0, -1)))
    val knob = rotateKnob(placing, layer)
    drawLine(accent, top, knob, OUTLINE.toPx())
    drawCircle(Color.White, radius, knob)
    drawCircle(accent, radius, knob, style = Stroke(OUTLINE.toPx() * 2))
    if (ends != null) {
        val ending = drag as? ObjectDrag.End
        val shown = ends.mapIndexed { index, at -> placing.toScreen(if (ending?.end == index) ending.at else at) }
        if (ending != null) {
            drawLine(accent, shown[0], shown[1], OUTLINE.toPx())
            ending.sites.forEach { site ->
                val at = placing.toScreen(site)
                val taken = at == placing.toScreen(ending.at) && ending.joined != null
                drawCircle(if (taken) accent else Color.White, radius * 0.7f, at)
                drawCircle(accent, radius * 0.7f, at, style = Stroke(OUTLINE.toPx()))
            }
        }
        shown.forEach { at ->
            drawCircle(Color.White, radius, at)
            drawCircle(accent, radius, at, style = Stroke(OUTLINE.toPx() * 2))
        }
    }
    for (handle in if (ends == null) BoxHandle.ALL else emptyList()) {
        val at = placing.toScreen(layer.handlePoint(handle))
        drawCircle(Color.White, radius, at)
        drawCircle(accent, radius, at, style = Stroke(OUTLINE.toPx()))
    }
    if (layer.kind == MODEL_KIND) drawTurnKnob(placing.toScreen(layer.rect.centreX, layer.rect.centreY), accent)
    val handles = objects.details?.takeIf { it.shape == layer.shape }?.handles.orEmpty()
    handles.forEachIndexed { index, (x, y) ->
        val moved = (drag as? ObjectDrag.Adjust)?.takeIf { it.handle == index }
        val at = placing.toScreen(layer, layer.rect.x + (moved?.x ?: x), layer.rect.y + (moved?.y ?: y))
        val diamond = Path().apply {
            moveTo(at.x, at.y - radius)
            lineTo(at.x + radius, at.y)
            lineTo(at.x, at.y + radius)
            lineTo(at.x - radius, at.y)
            close()
        }
        drawPath(diamond, ADJUST_COLOUR)
        drawPath(diamond, Color.Black, style = Stroke(OUTLINE.toPx()))
    }
}

private sealed interface Grip {
    data class Adjust(val index: Int) : Grip

    data class Point(val index: Int) : Grip

    data object Rotate : Grip

    data class Size(val handle: BoxHandle) : Grip

    data object Body : Grip

    data object Turn : Grip

    data class End(val index: Int) : Grip
}

private fun PointerInputScope.gripAt(vm: SlidesEditorViewModel, placing: Placing, at: Offset): Grip? {
    val objects = vm.objects
    val reach = REACH.toPx()
    val layer = objects.single
    if (layer != null && objects.editingPoints && !vm.readOnly) {
        val points = objects.details?.points.orEmpty().mapIndexed { index, point ->
            Grip.Point(index) to placing.toScreen(layer, layer.rect.x + point.x, layer.rect.y + point.y)
        }
        val nearest = points.minByOrNull { (it.second - at).getDistance() }
        if (nearest != null && (nearest.second - at).getDistance() <= reach) return nearest.first
    }
    if (layer != null) {
        if (layer.kind == MODEL_KIND && !vm.readOnly) {
            val side = minOf(layer.rect.width, layer.rect.height) * placing.scale
            val middle = placing.toScreen(layer.rect.centreX, layer.rect.centreY)
            if ((middle - at).getDistance() <= minOf(reach, side * TURN_REACH_SHARE)) return Grip.Turn
        }
        val knobs = mutableListOf<Pair<Grip, Offset>>()
        objects.details?.handles.orEmpty().forEachIndexed { index, (x, y) ->
            knobs += Grip.Adjust(index) to placing.toScreen(layer, layer.rect.x + x, layer.rect.y + y)
        }
        val (dx, dy) = turn(0f, -layer.rect.height / 2 - ROTATE_GAP.toPx() / placing.scale, layer.rotation)
        knobs += Grip.Rotate to placing.toScreen(layer.rect.centreX + dx, layer.rect.centreY + dy)
        val ends = objects.details?.takeIf { it.shape == layer.shape }?.connector?.ends
        ends?.forEachIndexed { index, at -> knobs += Grip.End(index) to placing.toScreen(at) }
        if (ends == null) BoxHandle.ALL.forEach { knobs += Grip.Size(it) to placing.toScreen(layer.handlePoint(it)) }
        val nearest = knobs.minByOrNull { (it.second - at).getDistance() }
        if (nearest != null) {
            val away = (nearest.second - at).getDistance()
            val inside = placing.toSlide(at).let { layer.near(it.x, it.y, 0f) }
            val middle = (placing.toScreen(layer.rect.centreX, layer.rect.centreY) - at).getDistance()
            // Inside a small object a knob takes the finger only when nearer than the middle, so it can still be moved.
            if (away <= reach && !(inside && away > middle)) return nearest.first
        }
    }
    val point = placing.toSlide(at)
    val slack = reach / 2 / placing.scale
    // While text is typed, a finger in the box places the caret; only its edge moves it.
    if (vm.editor != null) {
        if (layer == null) return null
        val inner = layer.near(point.x, point.y, -slack)
        return if (layer.near(point.x, point.y, slack) && !inner) Grip.Body else null
    }
    return if (objects.selectedLayers.any { it.near(point.x, point.y, slack) }) Grip.Body else null
}

/** Moves, sizes, turns and reshapes the selected objects with one finger. */
internal suspend fun PointerInputScope.dragObjects(vm: SlidesEditorViewModel, placing: () -> Placing) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val objects = vm.objects
        if (objects.selected.isEmpty() || vm.readOnly || down.isConsumed) return@awaitEachGesture
        val grip = gripAt(vm, placing(), down.position) ?: return@awaitEachGesture
        // A knob is taken at once; a body only once the finger moves, so a tap still reaches what is under it.
        var dragging = grip != Grip.Body
        if (dragging) down.consume()
        if (grip is Grip.Point) objects.pickPoint(grip.index)
        val start = placing().toSlide(down.position)
        var moved = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) {
                objects.cancelDrag()
                vm.models.cancel()
                return@awaitEachGesture
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                if (dragging) change.consume()
                break
            }
            if (!moved && (change.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
            if (!moved) {
                moved = true
                dragging = true
                if (grip == Grip.Body) objects.startMove()
            }
            change.consume()
            val here = placing()
            val point = here.toSlide(change.position)
            when (grip) {
                Grip.Turn -> objects.single?.let {
                    val (up, right) = modelTurn(it, change.position - down.position, density)
                    vm.models.drag(it.shape, up, right)
                }
                Grip.Body -> objects.move(point.x - start.x, point.y - start.y, SNAP_REACH.toPx() / here.scale)
                Grip.Rotate -> objects.rotate(start.x to start.y, point.x to point.y)
                is Grip.Size -> objects.resize(grip.handle, point.x, point.y)
                is Grip.Adjust -> objects.adjust(grip.index, point.x, point.y)
                is Grip.Point -> objects.movePoint(grip.index, point.x, point.y)
                is Grip.End -> objects.dragEnd(grip.index, point.x, point.y, REACH.toPx() / 2 / here.scale)
            }
        }
        when {
            grip == Grip.Turn -> if (moved) vm.models.drop() else vm.models.cancel()
            moved -> objects.drop()
            else -> objects.cancelDrag()
        }
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.ui.layout.OptionRow

private const val HIGHLIGHT_ALPHA = 0.45f
private val INK_WIDTHS = 1..40

private fun inkPointer(type: PointerType) = when (type) {
    PointerType.Stylus -> InkPointer.PEN
    PointerType.Eraser -> InkPointer.PEN_ERASER
    PointerType.Mouse -> InkPointer.MOUSE
    else -> InkPointer.FINGER
}

/** Feeds every pointer on the canvas to [ink]; those that draw are taken, the others are left to move the slide. */
internal suspend fun PointerInputScope.inkGestures(ink: SlideInk, placing: () -> Placing) {
    awaitPointerEventScope {
        while (true) {
            for (change in awaitPointerEvent().changes) {
                val at = placing().toSlide(change.position)
                val id = change.id.value
                val took = when {
                    change.changedToDownIgnoreConsumed() ->
                        ink.down(id, inkPointer(change.type), at.x, at.y, change.pressure)
                    change.changedToUpIgnoreConsumed() -> ink.up(id)
                    change.pressed -> ink.move(id, at.x, at.y, change.pressure)
                    else -> false
                }
                if (took) change.consume()
            }
        }
    }
}

/** The stroke under way, drawn until the engine has made it into an object. */
internal fun DrawScope.drawStroke(ink: SlideInk, placing: Placing) {
    val points = ink.stroke
    if (points.isEmpty() || ink.tool == InkTool.ERASER) return
    val colour = Color(android.graphics.Color.parseColor("#${ink.colour}"))
    val path = Path()
    points.forEachIndexed { index, point ->
        val x = placing.origin.x + point.x * placing.scale
        val y = placing.origin.y + point.y * placing.scale
        if (index == 0) path.moveTo(x, y)
        path.lineTo(x, y)
    }
    drawPath(
        path,
        if (ink.tool == InkTool.HIGHLIGHTER) colour.copy(alpha = HIGHLIGHT_ALPHA) else colour,
        style = Stroke(ink.width * placing.scale, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/** The colour and width of the pen or highlighter, and what the eraser takes. */
@Composable
internal fun InkSheet(ink: SlideInk, onDismiss: () -> Unit) {
    ScrollingSheet(stringResource(R.string.slides_draw_colour), onDismiss) {
        val highlighting = ink.tool == InkTool.HIGHLIGHTER
        Swatches { if (highlighting) ink.highlighterColour = it else ink.penColour = it }
        Stepper(stringResource(R.string.slides_draw_width), ink.width, INK_WIDTHS) {
            if (highlighting) ink.highlighterWidth = it else ink.penWidth = it
        }
        OptionRow(stringResource(R.string.slides_draw_whole), selected = ink.wholeStrokes) { ink.wholeStrokes = !ink.wholeStrokes }
    }
}

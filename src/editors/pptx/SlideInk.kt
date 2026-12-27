// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.InkPoint
import dev.kern.slidesbridge.ObjectOp

enum class InkTool { PEN, HIGHLIGHTER, ERASER }

/** What touches the slide. */
enum class InkPointer { FINGER, PEN, PEN_ERASER, MOUSE }

private const val PEN_WIDTH = 2
private const val HIGHLIGHTER_WIDTH = 12
private const val ERASER_RADIUS = 8f
private const val PEN_COLOUR = "E53935"
private const val HIGHLIGHTER_COLOUR = "FDD835"

/**
 * One stroke at a time, made from one pointer. Once a pen has drawn, a finger or the side of a hand no longer draws
 * until drawing is left; two fingers still move and zoom the slide.
 */
class SlideInk internal constructor(private val apply: (ObjectOp) -> Unit) {

    var drawing by mutableStateOf(false)
        private set
    var tool by mutableStateOf(InkTool.PEN)
        private set
    var penColour by mutableStateOf(PEN_COLOUR)
    var highlighterColour by mutableStateOf(HIGHLIGHTER_COLOUR)
    var penWidth by mutableStateOf(PEN_WIDTH)
    var highlighterWidth by mutableStateOf(HIGHLIGHTER_WIDTH)
    var wholeStrokes by mutableStateOf(false)

    /** The stroke under way, in slide points. */
    val stroke = mutableStateListOf<InkPoint>()

    private var pointer: Long? = null
    private var kind = InkPointer.FINGER
    private var penSeen = false

    val colour: String get() = if (tool == InkTool.HIGHLIGHTER) highlighterColour else penColour
    val width: Int get() = if (tool == InkTool.HIGHLIGHTER) highlighterWidth else penWidth

    fun start() {
        drawing = true
        penSeen = false
        cancel()
    }

    fun stop() {
        drawing = false
        cancel()
    }

    fun use(next: InkTool) {
        tool = next
        cancel()
    }

    /** A pointer goes down; true when it draws, so that nothing else takes it. */
    fun down(id: Long, from: InkPointer, x: Float, y: Float, pressure: Float): Boolean {
        val pen = from == InkPointer.PEN || from == InkPointer.PEN_ERASER
        if (pen) penSeen = true
        if (from == InkPointer.FINGER && penSeen) return false
        if (pointer != null) {
            // A pen takes over from the hand resting before it; a second finger makes the two a pinch.
            val handResting = pen && kind == InkPointer.FINGER
            if (!handResting) {
                if (kind == InkPointer.FINGER && from == InkPointer.FINGER) cancel()
                return false
            }
            cancel()
        }
        pointer = id
        kind = from
        stroke.add(point(x, y, pressure))
        return true
    }

    fun move(id: Long, x: Float, y: Float, pressure: Float): Boolean {
        if (id != pointer) return false
        stroke.add(point(x, y, pressure))
        return true
    }

    /** The drawing pointer is lifted: the stroke is made, or erased along, as one step of undo. */
    fun up(id: Long): Boolean {
        if (id != pointer) return false
        val points = stroke.toList()
        val erasing = tool == InkTool.ERASER || kind == InkPointer.PEN_ERASER
        cancel()
        if (erasing) {
            apply(ObjectOp.EraseStroke(points.map { it.x to it.y }, ERASER_RADIUS, wholeStrokes))
        } else {
            apply(ObjectOp.AddStroke(points, colour, width.toFloat(), tool == InkTool.HIGHLIGHTER))
        }
        return true
    }

    fun cancel() {
        pointer = null
        stroke.clear()
    }

    // Only a pen's pressure says anything; a finger and a mouse report a constant.
    private fun point(x: Float, y: Float, pressure: Float) =
        InkPoint(x, y, pressure.coerceIn(0f, 1f).takeIf { kind == InkPointer.PEN })
}

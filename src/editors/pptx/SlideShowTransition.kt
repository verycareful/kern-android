// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import dev.kern.slidesbridge.TransitionFrame
import dev.kern.slidesbridge.TransitionPiece
import kotlin.math.roundToInt

/**
 * A transition on its way: the slide left and the one arriving as still pictures, and the moment reached. A Morph has no
 * pieces and is one picture of its own, [morph].
 */
data class Passing(
    val from: Bitmap?,
    val to: Bitmap?,
    val duration: Double,
    val morphs: Pair<Int, Int>?,
    val startedAt: Long,
    val frame: TransitionFrame? = null,
    val morph: Bitmap? = null,
)

/**
 * The polygons of a piece with the matrix that carries the picture onto each. Four corners are carried as they are, in
 * perspective where the piece is turned; any other polygon is cut into triangles.
 */
internal fun pieceShapes(piece: TransitionPiece, picture: Size, slide: Size): List<Pair<Matrix, Path>> {
    val corners = piece.vertices
    val groups = when {
        corners.size < 3 -> emptyList()
        corners.size == 4 -> listOf(corners)
        else -> (1 until corners.size - 1).map { listOf(corners[0], corners[it], corners[it + 1]) }
    }
    return groups.mapNotNull { group ->
        val source = FloatArray(group.size * 2) { group[it / 2][it % 2] * if (it % 2 == 0) picture.width else picture.height }
        val at = FloatArray(group.size * 2) { group[it / 2][2 + it % 2] * if (it % 2 == 0) slide.width else slide.height }
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(source, 0, at, 0, group.size)) return@mapNotNull null
        val path = Path().apply {
            moveTo(at[0], at[1])
            for (i in 1 until group.size) lineTo(at[2 * i], at[2 * i + 1])
            close()
        }
        matrix to path
    }
}

/** The transition's moment over the slide's place. */
internal fun DrawScope.drawPassing(passing: Passing, placing: Placing, width: Float, height: Float) {
    val slide = Size(width * placing.scale, height * placing.scale)
    val end = placing.origin + Offset(slide.width, slide.height)
    clipRect(placing.origin.x, placing.origin.y, end.x, end.y) {
        drawRect(Color.Black, placing.origin, slide)
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas.save()
            canvas.translate(placing.origin.x, placing.origin.y)
            if (passing.morphs != null) {
                (passing.morph ?: passing.from)?.let { picture ->
                    canvas.drawBitmap(picture, null, android.graphics.RectF(0f, 0f, slide.width, slide.height), paint)
                }
            }
            for (piece in passing.frame?.pieces.orEmpty()) {
                val picture = (if (piece.arriving) passing.to else passing.from) ?: continue
                for ((matrix, path) in pieceShapes(piece, Size(picture.width.toFloat(), picture.height.toFloat()), slide)) {
                    canvas.save()
                    canvas.clipPath(path)
                    paint.alpha = (piece.opacity.coerceIn(0f, 1f) * 255).roundToInt()
                    canvas.drawBitmap(picture, matrix, paint)
                    if (piece.shade > 0f) canvas.drawColor(android.graphics.Color.argb(piece.shade.coerceAtMost(1f) * piece.opacity, 0f, 0f, 0f))
                    canvas.restore()
                }
            }
            val flash = passing.frame?.flash ?: 0f
            if (flash > 0f) {
                canvas.clipRect(0f, 0f, slide.width, slide.height)
                canvas.drawColor(android.graphics.Color.argb(flash.coerceAtMost(1f), 1f, 1f, 1f))
            }
            canvas.restore()
        }
    }
}

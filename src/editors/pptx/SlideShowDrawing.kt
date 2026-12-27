// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import dev.kern.slidesbridge.ShowPiece
import kotlin.math.roundToInt

/** Where a slide of [width] by [height] points stands whole and centred in [area] pixels. */
internal fun showPlacing(area: Size, width: Float, height: Float): Placing {
    val scale = minOf(area.width / width, area.height / height)
    return Placing(Offset((area.width - width * scale) / 2, (area.height - height * scale) / 2), scale)
}

/** The engine's `[a, b, c, d, e, f]`, where x' = ax + cy + e and y' = bx + dy + f. */
internal fun pieceMatrix(transform: FloatArray) = Matrix().apply {
    setValues(floatArrayOf(transform[0], transform[2], transform[4], transform[1], transform[3], transform[5], 0f, 0f, 1f))
}

/** The areas of a piece that show, as one path. */
internal fun clipPath(areas: List<FloatArray>) = Path().apply {
    for (points in areas) {
        if (points.size < 6) continue
        moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        close()
    }
}

/** The slide of [scene] at its moment, as the audience sees it. */
internal fun DrawScope.drawShowSlide(
    scene: ShowScene,
    pictures: Map<ShowPictureKey, LayerPicture>,
    placing: Placing,
    width: Float,
    height: Float,
    modelFrames: Map<Long, LayerPicture> = emptyMap(),
) {
    drawRect(Color.White, placing.origin, Size(width * placing.scale, height * placing.scale))
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val right = placing.origin.x + width * placing.scale
    val bottom = placing.origin.y + height * placing.scale
    withTransform({
        clipRect(placing.origin.x, placing.origin.y, right, bottom)
        translate(placing.origin.x, placing.origin.y)
        scale(placing.scale, placing.scale, pivot = Offset.Zero)
    }) {
        for (layer in listOfNotNull(scene.content.background) + scene.content.layers) {
            val pieces = scene.frame.layers[layer.id]
            val model = modelFrames[layer.id]
            if (pieces == null) {
                val picture = model ?: pictures[ShowPictureKey(scene.slide, layer.id, null)] ?: continue
                withTransform({ place(layer, null) }) { drawPicture(picture, paint) }
            } else {
                for (piece in pieces) {
                    val picture = model ?: pictures[ShowPictureKey(scene.slide, layer.id, piece.part)] ?: continue
                    drawPiece(piece, picture, paint)
                }
            }
        }
    }
}

private fun DrawScope.drawPiece(piece: ShowPiece, picture: LayerPicture, paint: Paint) {
    val bitmap = picture.bitmap ?: return
    if (!piece.visible || piece.opacity <= 0f) return
    drawIntoCanvas {
        val canvas = it.nativeCanvas
        canvas.save()
        canvas.concat(pieceMatrix(piece.transform))
        piece.clip?.let { areas -> canvas.clipPath(clipPath(areas)) }
        paint.alpha = (piece.opacity.coerceAtMost(1f) * 255).roundToInt()
        canvas.drawBitmap(bitmap, null, picture.target(), paint)
        paint.alpha = 255
        canvas.restore()
    }
}

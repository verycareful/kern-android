// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kern.R

/** The pen's and the pointer's colour, as PowerPoint starts with. */
private val MARK_COLOUR = Color(0xFFFF0000)

/** [MARK_COLOUR] as the engine reads a colour. */
internal const val SHOW_INK_COLOUR = "FF0000"

/** The pen's width in slide points, on screen and in the ink that is kept. */
internal const val SHOW_PEN_WIDTH = 3f
private const val LASER_RADIUS_DP = 6

/** What the audience sees: the slide with its marks, a blank page, or the black end. */
@Composable
internal fun ShowSurface(show: SlideShow, width: Float, height: Float, modifier: Modifier = Modifier) {
    Box(modifier.background(if (show.standing?.blank == true) Color.White else Color.Black)) {
        val scene = show.scene
        when {
            show.ended -> Text(
                stringResource(R.string.slides_show_ended),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).padding(32.dp),
            )
            show.standing?.blank == null && scene != null -> Canvas(Modifier.fillMaxSize()) {
                val placing = showPlacing(size, width, height)
                drawShowSlide(scene, show.pictures, placing, width, height)
                drawMarks(show, scene.slide, placing)
            }
        }
    }
}

private fun DrawScope.drawMarks(show: SlideShow, slide: Int, placing: Placing) {
    fun at(x: Float, y: Float) = Offset(placing.origin.x + x * placing.scale, placing.origin.y + y * placing.scale)
    for (stroke in show.strokes) {
        if (stroke.slide != slide) continue
        for (i in 1 until stroke.points.size) {
            val (ax, ay) = stroke.points[i - 1]
            val (bx, by) = stroke.points[i]
            drawLine(MARK_COLOUR, at(ax, ay), at(bx, by), SHOW_PEN_WIDTH * placing.scale, StrokeCap.Round)
        }
    }
    show.laser?.let { (x, y) -> drawCircle(MARK_COLOUR, LASER_RADIUS_DP.dp.toPx(), at(x, y)) }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.kern.R
import dev.kern.slidesbridge.LayerOrigin
import kotlinx.coroutines.delay

/** The pen's and the pointer's colour, as PowerPoint starts with. */
private val MARK_COLOUR = Color(0xFFFF0000)

/** [MARK_COLOUR] as the engine reads a colour. */
internal const val SHOW_INK_COLOUR = "FF0000"

/** The pen's width in slide points, on screen and in the ink that is kept. */
internal const val SHOW_PEN_WIDTH = 3f
private const val LASER_RADIUS_DP = 6
private const val CAPTION_TICK_MS = 100L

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
            show.standing?.blank == null && show.passing != null -> Canvas(Modifier.fillMaxSize()) {
                show.passing?.let { drawPassing(it, showPlacing(size, width, height), width, height) }
            }
            show.standing?.blank == null && scene != null -> Canvas(Modifier.fillMaxSize()) {
                val placing = showPlacing(size, width, height)
                drawShowSlide(scene, show.pictures, placing, width, height, show.modelFrames)
                drawMarks(show, scene.slide, placing)
            }
        }
        if (show.standing?.blank == null && scene != null && !show.ended) {
            ShowVideos(show, scene, width, height)
            ShowCaptions(show.media, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/**
 * What a screen reader hears of the show: where it stands and the slide's objects, said again when either changes. A
 * screen reader takes the swipes and taps for itself, so the show's moves are its actions.
 */
@Composable
internal fun Modifier.spokenShow(show: SlideShow, slides: List<Int>): Modifier {
    val scene = show.scene
    var heard by remember { mutableStateOf("") }
    val number = scene?.let { slides.indexOf(it.slide) + 1 }?.takeIf { it > 0 }
    val place = number?.let { stringResource(R.string.slides_a11y_slide, it, slides.size) }
    LaunchedEffect(scene?.content, place) {
        if (scene == null || place == null) return@LaunchedEffect
        heard = (listOf(place) + show.spoken(scene).map { it.words }).joinToString(SPOKEN_PAUSE)
    }
    val words = when {
        show.ended -> stringResource(R.string.slides_show_ended)
        show.standing?.blank == true -> stringResource(R.string.slides_show_white)
        show.standing?.blank == false -> stringResource(R.string.slides_show_black)
        else -> heard
    }
    val next = stringResource(R.string.slides_show_next_slide)
    val previous = stringResource(R.string.slides_a11y_previous_slide)
    val end = stringResource(R.string.slides_show_end)
    return semantics {
        contentDescription = words
        liveRegion = LiveRegionMode.Polite
        onClick(next) {
            show.next()
            true
        }
        customActions = listOf(
            CustomAccessibilityAction(previous) {
                show.previous()
                true
            },
            CustomAccessibilityAction(end) {
                show.stop()
                true
            },
        )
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

/** Each playing video where its shape stands, or over the whole screen. */
@Composable
private fun ShowVideos(show: SlideShow, scene: ShowScene, width: Float, height: Float) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val area = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val placing = showPlacing(area, width, height)
        for (playing in show.media.playing.values) {
            val clip = playing.clip
            if (!clip.video || (clip.hideWhenStopped && playing.stopped)) continue
            val layer = scene.content.layers.lastOrNull { it.origin == LayerOrigin.SLIDE && it.shape == clip.shape } ?: continue
            val rect = if (clip.fullScreen) dev.kern.slidesbridge.Box(0f, 0f, width, height) else layer.rect
            key(clip.shape) {
                AndroidView(
                    factory = { context ->
                        TextureView(context).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                private var surface: Surface? = null

                                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
                                    surface = Surface(texture).also(playing.player::show)
                                }

                                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = Unit

                                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                    playing.player.show(null)
                                    surface?.release()
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = with(LocalDensity.current) {
                        Modifier
                            .offset((placing.origin.x + rect.x * placing.scale).toDp(), (placing.origin.y + rect.y * placing.scale).toDp())
                            .size((rect.width * placing.scale).toDp(), (rect.height * placing.scale).toDp())
                    },
                )
            }
        }
    }
}

/** The words of the playing clip's captions, and the button that picks the track or turns them off. */
@Composable
private fun ShowCaptions(media: ShowMedia, modifier: Modifier) {
    val playing = media.captioned ?: return
    var words by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(playing, media.track) {
        while (true) {
            words = playing.tracks.getOrNull(media.track)?.let { cueAt(it, playing.player.position) }
            delay(CAPTION_TICK_MS)
        }
    }
    Column(modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        words?.let {
            Text(
                it,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        TextButton(onClick = { media.nextTrack(playing.tracks.size) }, modifier = Modifier.align(Alignment.End)) {
            val name = playing.clip.captions.getOrNull(media.track)
            Text(
                if (name == null) stringResource(R.string.slides_captions_off) else stringResource(R.string.slides_captions_on, name),
                color = Color.White,
                modifier = Modifier.background(Color(0x99000000)).padding(horizontal = 6.dp),
            )
        }
    }
}

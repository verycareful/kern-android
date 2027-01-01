// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.ModelLook
import dev.kern.slidesbridge.Picture
import dev.kern.slidesbridge.SlidesDeck
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The most pixels one object's whole picture may take; sharper than that, only the part on screen is painted. */
private const val MAX_LAYER_PIXELS = 4_000_000.0

/** The longest side the engine paints a model on the move. */
private const val MODEL_SIDE = 1024.0

/** The longest side a picture may have, within what a phone's graphics chip draws. */
private const val MAX_SIDE = 4096.0

private const val BYTES_PER_PIXEL = 4

data class PictureKey(val slide: Int, val layer: Long)

/** A painted object, placed at [left], [top] in pixels of the slide at [scale]; [bitmap] is null where it draws nothing. */
class LayerPicture(
    val bitmap: Bitmap?,
    val revision: Long,
    val scale: Double,
    val left: Int,
    val top: Int,
    /** The part of the slide asked for, or null for the whole object. */
    val area: Box?,
    /** The emphasis a slide show painted it with, or null for none. */
    val emphasis: String? = null,
) {
    val bytes: Long get() = bitmap?.allocationByteCount?.toLong() ?: 0L
}

/** The scale [box]'s whole picture is painted at when [wanted] pixels to the point are asked for. */
fun paintingScale(wanted: Double, box: Box): Double {
    val width = box.width.toDouble().coerceAtLeast(1.0)
    val height = box.height.toDouble().coerceAtLeast(1.0)
    val byArea = sqrt(MAX_LAYER_PIXELS / (width * height))
    val bySide = MAX_SIDE / maxOf(width, height)
    return min(wanted, min(byArea, bySide))
}

/**
 * The painted objects a screen may show, kept within [budget] bytes. Pictures of other slides go first; the slide on
 * screen keeps its own. Only pictures are dropped: the deck itself is the engine's.
 */
class SlidePictures(private val budget: Long) {
    /** Each object's whole picture. */
    val whole = mutableStateMapOf<PictureKey, LayerPicture>()

    /** The visible part of an object, sharper than its whole picture, while zoomed in. */
    val detail = mutableStateMapOf<PictureKey, LayerPicture>()

    val thumbnails = mutableStateMapOf<Int, Bitmap>()

    /** The order whole pictures were kept in, oldest first. */
    private val order = LinkedHashSet<PictureKey>()

    fun put(key: PictureKey, picture: LayerPicture, shown: Int) {
        whole[key] = picture
        order.remove(key)
        order.add(key)
        trimTo(budget, shown)
    }

    private fun bytes(): Long = whole.values.sumOf { it.bytes } + thumbnails.values.sumOf { it.allocationByteCount.toLong() }

    private fun trimTo(limit: Long, shown: Int) {
        var held = bytes()
        if (held <= limit) return
        for (key in order.toList()) {
            if (held <= limit) return
            if (key.slide == shown) continue
            held -= whole.remove(key)?.bytes ?: 0L
            order.remove(key)
        }
        for (slide in thumbnails.keys.toList()) {
            if (held <= limit) return
            held -= thumbnails.remove(slide)?.allocationByteCount?.toLong() ?: 0L
        }
    }

    /** Forgets the pictures that a change made stale enough to mislead: the thumbnails of the changed slides. */
    fun changed(slides: Collection<Int>) {
        slides.forEach(thumbnails::remove)
    }

    /** Gives memory back to the system, keeping the shown slide's pictures unless [everything] goes. */
    fun drop(shown: Int, everything: Boolean) {
        detail.clear()
        thumbnails.clear()
        val gone = whole.keys.filter { everything || it.slide != shown }
        gone.forEach {
            whole.remove(it)
            order.remove(it)
        }
    }

    fun clear() = drop(shown = -1, everything = true)
}

/**
 * Paints through the engine into one buffer that grows to the largest picture asked for. Only one thread may paint at
 * a time.
 */
class SlidePainter(private val deck: SlidesDeck) {
    private var buffer: ByteBuffer = ByteBuffer.allocateDirect(0)

    private fun room(width: Double, height: Double): ByteBuffer {
        val bytes = BYTES_PER_PIXEL * (ceil(width).toInt() + 1) * (ceil(height).toInt() + 1)
        if (buffer.capacity() < bytes) buffer = ByteBuffer.allocateDirect(bytes)
        buffer.clear()
        return buffer
    }

    /** Paints [layer] at [scale], or the part of it in [area]. */
    fun layer(slide: Int, layer: LayerInfo, scale: Double, area: Box?, job: Long): Pair<LayerPicture, Picture> {
        val box = area ?: layer.bounds
        val into = room(box.width * scale, box.height * scale)
        val picture = deck.render(slide, layer.id, layer.revision, scale, area, job, into)
        return LayerPicture(bitmap(picture, into), layer.revision, scale, picture.left, picture.top, area) to picture
    }

    /** Paints one part of [layer] that an animation moves on its own; [area] is where it rests. */
    fun piece(slide: Int, layer: LayerInfo, part: String?, scale: Double, area: Box, job: Long, emphasis: String? = null): LayerPicture {
        val into = room(area.width * scale, area.height * scale)
        val picture = deck.renderPiece(slide, layer, part, scale, area, job, into, emphasis)
        return LayerPicture(bitmap(picture, into), layer.revision, scale, picture.left, picture.top, area, emphasis)
    }

    /**
     * The model of [layer] seen as [look] says, painted small as one on the move is, as a picture standing about the
     * middle of the layer's shape, which is turned and mirrored as the layer's own picture is.
     */
    fun model(slide: Int, layer: LayerInfo, look: ModelLook, job: Long): LayerPicture {
        val into = room(MODEL_SIDE, MODEL_SIDE)
        val shot = deck.modelPicture(slide, layer.shape, look.copy(moving = true), job, into)
        val scale = shot.picture.width / shot.width.toDouble()
        val left = ((layer.rect.centreX - shot.width / 2) * scale).roundToInt()
        val top = ((layer.rect.centreY - shot.height / 2) * scale).roundToInt()
        return LayerPicture(bitmap(shot.picture, into), layer.revision, scale, left, top, null)
    }

    /** The whole slide at [step] of its animations, for a transition. */
    fun still(slide: Int, step: Int?, width: Int, ratio: Float, job: Long): Bitmap? {
        val into = room(width.toDouble(), (width * ratio).toDouble())
        return bitmap(deck.still(slide, step, width, job, into), into)
    }

    fun morph(from: Int, to: Int, ms: Double, width: Int, ratio: Float, job: Long): Bitmap? {
        val into = room(width.toDouble(), (width * ratio).toDouble())
        return bitmap(deck.morphPicture(from, to, ms, width, job, into), into)
    }

    /** The whole slide, [width] pixels wide, where [ratio] is the slide's height over its width. */
    fun thumbnail(slide: Int, width: Int, ratio: Float, job: Long): Bitmap? {
        val into = room(width.toDouble(), (width * ratio).toDouble())
        return bitmap(deck.thumbnail(slide, width, job, into), into)
    }

    /** The engine's premultiplied RGBA rows are the memory order of an `ARGB_8888` bitmap. */
    private fun bitmap(picture: Picture, pixels: ByteBuffer): Bitmap? {
        if (picture.width <= 0 || picture.height <= 0) return null
        pixels.position(0).limit(picture.width * picture.height * BYTES_PER_PIXEL)
        return Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
            .also { it.copyPixelsFromBuffer(pixels) }
    }
}

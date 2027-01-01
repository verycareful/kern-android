// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import kotlin.math.roundToInt
import java.nio.ByteOrder
import java.nio.ByteBuffer
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import dev.kern.R
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.slidesbridge.Box
import java.io.File
import java.util.UUID

/** The picture types a deck keeps as they are. */
private const val VECTOR_HEAD = 64 * 1024
private const val EMF_SIGNATURE = 0x464D4520
private val WMF_KEY = 0x9AC6CDD7.toInt()
private val SVG_TAG = Regex("<svg[\\s>][^>]*>?")
private val VIEW_BOX = Regex("\\sviewBox\\s*=\\s*[\"']([^\"']*)[\"']")
private val SVG_WIDTH = Regex("\\swidth\\s*=\\s*[\"']\\s*([0-9.]+)")
private val SVG_HEIGHT = Regex("\\sheight\\s*=\\s*[\"']\\s*([0-9.]+)")
private val BETWEEN = Regex("[\\s,]+")
private val KEPT_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/bmp", "image/tiff")

/** The share of the slide a new picture is fitted into, each way. */
private const val PICTURE_SHARE = 0.5f

private const val JPEG_QUALITY = 95

/** The most pixels decoded to turn a picture or change its type; a larger one is halved until it fits. */
private const val MOST_DECODED = 24_000_000L

/** A picture ready to go on a slide: a file the engine reads, and its size in pixels as it is shown. */
data class PickedPicture(val file: File, val width: Int, val height: Int) {
    /** A box in the middle of a slide [slideWidth] by [slideHeight] points, in the picture's proportions. */
    fun box(slideWidth: Float, slideHeight: Float): Box {
        val across = slideWidth * PICTURE_SHARE
        val down = slideHeight * PICTURE_SHARE
        val scale = minOf(across / width.coerceAtLeast(1), down / height.coerceAtLeast(1))
        val w = width * scale
        val h = height * scale
        return Box((slideWidth - w) / 2, (slideHeight - h) / 2, w, h)
    }
}

/**
 * Copies a picked picture into a file the engine can read. A photo stored on its side is turned upright, since the deck
 * would otherwise show it as stored, and a type a deck does not keep, such as HEIC or WebP, is rewritten.
 */
object PicturePick {

    /** [vectors] keeps an SVG, EMF or WMF as it is, for the one place the engine takes them: putting a picture in. */
    fun prepare(context: Context, source: Uri, folder: File, vectors: Boolean = false): PickedPicture {
        val file = File(folder, "picture-${UUID.randomUUID()}")
        val input = context.contentResolver.openInputStream(source)
            ?: throw UiTextIOException(uiText(R.string.slides_picture_failed))
        input.use { from -> file.outputStream().use { from.copyTo(it) } }
        if (vectors) {
            vectorSize(head(file))?.let { (width, height) -> return PickedPicture(file, width, height) }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val turn = uprightTurn(orientationOf(file))
        val kept = bounds.outMimeType in KEPT_TYPES
        if (kept && turn == null) {
            // A TIFF's size is not read here; a square is assumed, which the reader can resize.
            return PickedPicture(file, bounds.outWidth.coerceAtLeast(1), bounds.outHeight.coerceAtLeast(1))
        }
        return rewrite(file, bounds, turn)
    }

    private fun head(file: File): ByteArray = file.inputStream().use { from ->
        val into = ByteArray(minOf(file.length(), VECTOR_HEAD.toLong()).toInt())
        var read = 0
        while (read < into.size) {
            val n = from.read(into, read, into.size - read)
            if (n < 0) break
            read += n
        }
        into.copyOf(read)
    }

    /** The shape of a vector picture that starts with [head], as a width and a height in its own units, or null for any other file. */
    fun vectorSize(head: ByteArray): Pair<Int, Int>? {
        val bytes = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
        fun size(width: Int, height: Int) = if (width > 0 && height > 0) width to height else 1 to 1
        // An EMF's header: record type 1, and ' EMF' at byte 40. Its frame is at byte 24.
        if (head.size >= 44 && bytes.getInt(0) == 1 && bytes.getInt(40) == EMF_SIGNATURE) {
            return size(bytes.getInt(32) - bytes.getInt(24), bytes.getInt(36) - bytes.getInt(28))
        }
        // A placeable WMF, with its box at byte 6.
        if (head.size >= 14 && bytes.getInt(0) == WMF_KEY) {
            return size(bytes.getShort(10) - bytes.getShort(6), bytes.getShort(12) - bytes.getShort(8))
        }
        val tag = SVG_TAG.find(String(head, Charsets.UTF_8))?.value ?: return null
        val box = VIEW_BOX.find(tag)?.groupValues?.get(1)?.trim()?.split(BETWEEN)?.mapNotNull(String::toFloatOrNull)
        if (box?.size == 4) return size(box[2].roundToInt(), box[3].roundToInt())
        fun side(pattern: Regex) = pattern.find(tag)?.groupValues?.get(1)?.toFloatOrNull()?.roundToInt() ?: 0
        return size(side(SVG_WIDTH), side(SVG_HEIGHT))
    }

    private fun orientationOf(file: File): Int =
        runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    /** What turns a picture stored with [orientation] upright, or null where it is already. */
    fun uprightTurn(orientation: Int): Matrix? {
        val (degrees, mirrored) = when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
            ExifInterface.ORIENTATION_TRANSPOSE -> 90f to true
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
            ExifInterface.ORIENTATION_TRANSVERSE -> 270f to true
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
            else -> return null
        }
        return Matrix().apply {
            if (mirrored) postScale(-1f, 1f)
            postRotate(degrees)
        }
    }

    private fun rewrite(file: File, bounds: BitmapFactory.Options, turn: Matrix?): PickedPicture {
        val failed = { UiTextIOException(uiText(R.string.slides_picture_failed)) }
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > MOST_DECODED) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: throw failed()
        val upright = turn?.let { Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, it, true) } ?: decoded
        val format = if (upright.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val written = File(file.parentFile, "${file.name}.${if (format == Bitmap.CompressFormat.PNG) "png" else "jpg"}")
        written.outputStream().use { if (!upright.compress(format, JPEG_QUALITY, it)) throw failed() }
        file.delete()
        return PickedPicture(written, upright.width, upright.height)
    }
}

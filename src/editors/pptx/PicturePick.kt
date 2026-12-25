// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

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

    fun prepare(context: Context, source: Uri, folder: File): PickedPicture {
        val file = File(folder, "picture-${UUID.randomUUID()}")
        val input = context.contentResolver.openInputStream(source)
            ?: throw UiTextIOException(uiText(R.string.slides_picture_failed))
        input.use { from -> file.outputStream().use { from.copyTo(it) } }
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

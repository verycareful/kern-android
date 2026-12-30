// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import dev.kern.R
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.layout.OptionRow
import dev.kern.slidesbridge.ClipStart
import dev.kern.slidesbridge.MediaChange
import dev.kern.slidesbridge.ShowClip
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

/** The kinds of file a clip is picked from. */
private val CLIP_TYPES = arrayOf("audio/*", "video/*")

/** The volumes offered, in percent. */
private val VOLUMES = listOf(25, 50, 75, 100)

private const val POSTER_QUALITY = 90

/** A copy of the clip at [source] in [folder], under an extension the engine knows the format by. */
internal fun copyClip(context: Context, source: Uri, folder: File): File {
    val name = DocumentIo.displayName(context, source)
    val extension = name.substringAfterLast('.', "").lowercase().ifEmpty {
        context.contentResolver.getType(source)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }.orEmpty()
    }
    val copy = File(folder, "clip-${UUID.randomUUID()}.$extension")
    val stream = context.contentResolver.openInputStream(source) ?: throw IOException(name)
    try {
        stream.use { input -> copy.outputStream().use(input::copyTo) }
    } catch (e: IOException) {
        copy.delete()
        throw e
    }
    return copy
}

/** The first frame of the video in [clip] as a picture in [folder], or null where there is none or it cannot be read. */
internal fun firstFrame(clip: File, folder: File): File? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(clip.path)
        val frame = retriever.frameAtTime ?: return null
        File(folder, "poster-${UUID.randomUUID()}.jpg").also { poster ->
            poster.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, POSTER_QUALITY, it) }
        }
    } catch (_: RuntimeException) {
        null
    } finally {
        retriever.release()
    }
}

@Composable
internal fun rememberClipPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onPicked) }
    return { launcher.launch(CLIP_TYPES) }
}

/** How the selected clip plays. */
@Composable
internal fun PlaybackSheet(vm: SlidesEditorViewModel, onDismiss: () -> Unit) {
    val clip = remember(vm.content) { vm.selectedClip() } ?: return
    val pickPoster = rememberPicturePicker {
        vm.setPoster(clip.shape, it)
        onDismiss()
    }
    fun change(change: MediaChange) {
        vm.objects.apply(dev.kern.slidesbridge.ObjectOp.SetMedia(clip.shape, change))
        onDismiss()
    }
    ScrollingSheet(stringResource(R.string.slides_playback), onDismiss) {
        listOf(
            ClipStart.WHEN_CLICKED to R.string.slides_starts_clicked,
            ClipStart.IN_CLICK_SEQUENCE to R.string.slides_starts_sequence,
            ClipStart.AUTOMATICALLY to R.string.slides_starts_auto,
        ).forEach { (start, label) ->
            OptionRow(stringResource(label), selected = clip.start == start) { change(MediaChange(start = start)) }
        }
        Toggles(clip, ::change)
        SheetLabel(stringResource(R.string.slides_volume))
        Choices(
            VOLUMES.map { stringResource(R.string.common_zoom_percent, it) },
            VOLUMES.indexOf((clip.volume * 100).roundToInt()),
        ) { change(MediaChange(volume = VOLUMES[it] / 100.0)) }
        Seconds(R.string.slides_trim_start, clip.trimStart) { change(MediaChange(trim = it to clip.trimEnd)) }
        Seconds(R.string.slides_trim_end, clip.trimEnd) { change(MediaChange(trim = clip.trimStart to it)) }
        Seconds(R.string.slides_fade_in, clip.fadeIn) { change(MediaChange(fade = it to clip.fadeOut)) }
        Seconds(R.string.slides_fade_out, clip.fadeOut) { change(MediaChange(fade = clip.fadeIn to it)) }
        SheetActionRow(KernIcons.Image, stringResource(R.string.slides_poster), pickPoster)
    }
}

@Composable
private fun Toggles(clip: ShowClip, change: (MediaChange) -> Unit) {
    OptionRow(stringResource(R.string.slides_loop), selected = clip.loop) { change(MediaChange(loop = !clip.loop)) }
    OptionRow(stringResource(R.string.slides_mute), selected = clip.mute) { change(MediaChange(mute = !clip.mute)) }
    OptionRow(stringResource(R.string.slides_hide_stopped), selected = clip.hideWhenStopped) {
        change(MediaChange(hideWhenStopped = !clip.hideWhenStopped))
    }
    if (clip.video) {
        OptionRow(stringResource(R.string.slides_full_screen), selected = clip.fullScreen) {
            change(MediaChange(fullScreen = !clip.fullScreen))
        }
    }
}

/** A time typed in seconds, kept in milliseconds. */
@Composable
private fun Seconds(label: Int, ms: Double, onSet: (Double) -> Unit) {
    var typed by remember { mutableStateOf(if (ms > 0) (ms / 1000.0).toString() else "") }
    SheetField(stringResource(label), typed, singleLine = true) { typed = it }
    val seconds = typed.trim().replace(',', '.').toDoubleOrNull()
    if (seconds != null && seconds >= 0 && seconds * 1000.0 != ms) {
        SheetActionRow(KernIcons.Check, stringResource(R.string.common_ok), { onSet(seconds * 1000.0) })
    }
}

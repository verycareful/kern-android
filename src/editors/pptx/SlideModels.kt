// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.shared.io.DocumentIo
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.ModelInfo
import dev.kern.slidesbridge.ModelLook
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The layer kind of a 3-D model. */
internal const val MODEL_KIND = "model"

/** The views a model can be given at once, as turns about x, y and z in degrees. */
enum class ModelView(val turns: List<Double>) {
    FRONT(listOf(0.0, 0.0, 0.0)),
    BACK(listOf(0.0, 180.0, 0.0)),
    LEFT(listOf(0.0, 90.0, 0.0)),
    RIGHT(listOf(0.0, 270.0, 0.0)),
    TOP(listOf(90.0, 0.0, 0.0)),
    BOTTOM(listOf(270.0, 0.0, 0.0)),
}

/**
 * A model seen as a drag has it, drawn by frames of its own while its layer still shows the view it had, which is the
 * revision [from].
 */
class TurnedModel(val slide: Int, val layer: Long, val shape: Int, val from: Long, val picture: LayerPicture?) {
    internal fun showing(picture: LayerPicture) = TurnedModel(slide, layer, shape, from, picture)
}

/** What [SlideModels] needs of the editor it belongs to. */
internal interface ModelHost {
    val openDeck: SlidesDeck?
    val shownSlide: Int?

    fun layer(shape: Int): LayerInfo?

    /** The model of [layer] painted as [look] says, or null where there is nothing to paint with. */
    suspend fun paint(slide: Int, layer: LayerInfo, look: ModelLook): LayerPicture?

    /** Makes [op] on the shown slide, and says whether it was made. */
    fun apply(op: ObjectOp): Boolean

    fun report(e: SlidesException)
}

/** Turns the 3-D models of the shown slide: by dragging, drawn small while the finger moves, or to a named view. */
class SlideModels internal constructor(private val host: ModelHost, private val scope: CoroutineScope) {

    var turned by mutableStateOf<TurnedModel?>(null)
        private set

    private var dragging = false
    private var aboutUp = 0.0
    private var aboutRight = 0.0
    private var wanted = false
    private var painting: Job? = null

    /** The finger has turned [shape] by [up] degrees about the screen's vertical and [right] about its horizontal. */
    fun drag(shape: Int, up: Double, right: Double) {
        val slide = host.shownSlide ?: return
        val layer = host.layer(shape) ?: return
        if (!dragging) {
            dragging = true
            val before = turned?.takeIf { it.slide == slide && it.shape == shape }?.picture
            turned = TurnedModel(slide, layer.id, shape, layer.revision, before)
        }
        aboutUp = up
        aboutRight = right
        wanted = true
        if (painting?.isActive != true) painting = scope.launch { paintLatest() }
    }

    /** Paints the view the finger is at, and again while it has moved on, so frames never queue up. */
    private suspend fun paintLatest() {
        while (wanted) {
            wanted = false
            val at = turned ?: return
            val layer = host.layer(at.shape) ?: return
            val look = ModelLook(drag = aboutUp to aboutRight)
            val picture = try {
                host.paint(at.slide, layer, look)
            } catch (e: SlidesException) {
                host.report(e)
                null
            }
            val now = turned
            if (picture != null && now != null && now.shape == at.shape && now.slide == at.slide) turned = now.showing(picture)
        }
    }

    /** The finger is lifted: the whole drag is made as one turn, so one undo takes it back. */
    fun drop() {
        if (!dragging) return
        dragging = false
        wanted = false
        val at = turned ?: return
        if (aboutUp == 0.0 && aboutRight == 0.0 || !host.apply(ObjectOp.RotateModel(at.shape, aboutUp, aboutRight))) {
            turned = null
        }
    }

    /** The drag is given up, and the model stays as it was. */
    fun cancel() {
        if (!dragging) return
        dragging = false
        wanted = false
        turned = null
    }

    /** The layer's own picture at [revision] is here; it takes over from the drag's frames once it shows the turn. */
    fun painted(slide: Int, layer: Long, revision: Long) {
        val at = turned ?: return
        if (!dragging && at.slide == slide && at.layer == layer && revision != at.from) turned = null
    }

    /** The slide shown, or what is on it, changes apart from a drag. */
    fun forget() {
        dragging = false
        wanted = false
        turned = null
    }

    fun setView(shape: Int, view: ModelView) {
        forget()
        host.apply(ObjectOp.SetView(shape, view.turns))
    }

    /** The turns and animations of [shape], or null where the engine cannot say. */
    fun info(shape: Int): ModelInfo? {
        val open = host.openDeck ?: return null
        val slide = host.shownSlide ?: return null
        return try {
            open.modelInfo(slide, shape)
        } catch (e: SlidesException) {
            host.report(e)
            null
        }
    }
}

/** A copy of the picked model in [folder], which the engine reads and the caller deletes. */
internal fun copyModel(context: Context, source: Uri, folder: File): File {
    val copy = File(folder, "model-${UUID.randomUUID()}.glb")
    val stream = context.contentResolver.openInputStream(source)
        ?: throw IOException(DocumentIo.displayName(context, source))
    try {
        stream.use { input -> copy.outputStream().use(input::copyTo) }
    } catch (e: IOException) {
        copy.delete()
        throw e
    }
    return copy
}

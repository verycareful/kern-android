// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import kotlin.math.hypot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.slidesbridge.ChartStacking
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.Colour
import dev.kern.slidesbridge.ColourRef
import dev.kern.slidesbridge.ConnectorEnd
import dev.kern.slidesbridge.EffectDetails
import dev.kern.slidesbridge.NewShadow
import dev.kern.slidesbridge.Changes
import dev.kern.slidesbridge.Guide
import dev.kern.slidesbridge.LayerInfo
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.NewEffects
import dev.kern.slidesbridge.ObjectDetails
import dev.kern.slidesbridge.ObjectEntry
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.Joint
import dev.kern.slidesbridge.OutlinePoint
import dev.kern.slidesbridge.ThreeDChange
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlidesDeck
import dev.kern.slidesbridge.SlidesException
import dev.kern.slidesbridge.TableOp
import java.util.Locale

/** How far a new shape, text box or table is made, as a share of the slide. */
private const val RICH_WIDTH = 0.7f
private const val RICH_HEIGHT = 0.6f
private const val NEW_WIDTH = 0.4f
private const val NEW_HEIGHT = 0.25f
private const val NEW_ROW_HEIGHT = 30f

/** The least side a resized object keeps, in points. */
private const val LEAST_SIDE = 4f

/** What a finger is doing to the selected objects, before the change is made. */
sealed interface ObjectDrag {
    /** [dx], [dy] in slide points, with the guides snapped to. */
    data class Move(val dx: Float, val dy: Float, val lines: List<Guide> = emptyList()) : ObjectDrag

    data class Resize(val to: Box) : ObjectDrag

    data class Rotate(val by: Float) : ObjectDrag

    /** A yellow handle dragged to [x], [y] in its box's points. */
    data class Adjust(val handle: Int, val x: Float, val y: Float) : ObjectDrag

    /** A point of a custom outline, numbered as the details list them, dragged to [x], [y] in its box's points. */
    data class Point(val index: Int, val x: Float, val y: Float) : ObjectDrag

    /**
     * A connector's end, 0 the first and 1 the last, dragged to [at] on the slide. [sites] are those of the object it is
     * over, and [joined] the one of them that would take it.
     */
    data class End(val end: Int, val at: Pair<Float, Float>, val sites: List<Pair<Float, Float>>, val joined: Joint?) : ObjectDrag
}

/** What [SlideObjects] needs of the editor it belongs to. */
internal interface ObjectHost {
    val openDeck: SlidesDeck?
    val shownSlide: Int?
    val shownLayers: List<LayerInfo>
    val slideWidth: Float
    val slideHeight: Float

    /** Makes [edits] as one step, or says why not. */
    fun change(edits: List<SlideEdit>, name: String? = null): Changes?

    fun report(e: SlidesException)
}

/** Which objects of the shown slide are selected, and what is done to them. */
class SlideObjects internal constructor(private val host: ObjectHost) {

    /** The shapes selected, by id, top-level ones of the slide. */
    var selected by mutableStateOf<List<Int>>(emptyList())
        private set

    /** What the one selected object shows; null when none or several are selected. */
    var details by mutableStateOf<ObjectDetails?>(null)
        private set

    /** A tap adds to the selection instead of replacing it. */
    var picking by mutableStateOf(false)

    var drag by mutableStateOf<ObjectDrag?>(null)
        private set

    private var guides: List<Guide> = emptyList()

    fun layer(shape: Int): LayerInfo? =
        host.shownLayers.firstOrNull { it.origin == LayerOrigin.SLIDE && it.shape == shape }

    val selectedLayers: List<LayerInfo> get() = selected.mapNotNull(::layer)

    /** The one selected object's layer, when just one is selected. */
    val single: LayerInfo? get() = selected.singleOrNull()?.let(::layer)

    fun select(shapes: List<Int>) {
        if (shapes != selected) {
            selected = shapes
            drag = null
            editingPoints = false
            pickedPoint = null
        }
        refresh()
    }

    /** Selects [shape], or, while picking, adds it to or takes it from the selection. */
    fun tap(shape: Int) {
        select(if (!picking) listOf(shape) else if (shape in selected) selected - shape else selected + shape)
    }

    fun clear() {
        picking = false
        select(emptyList())
    }

    /** Reads the selected object's details again, and drops what the slide no longer holds. */
    fun refresh() {
        val layers = host.shownLayers
        if (layers.isNotEmpty()) {
            val here = layers.filter { it.origin == LayerOrigin.SLIDE }.map { it.shape }.toSet()
            if (!here.containsAll(selected)) selected = selected.filter { it in here }
        }
        val one = selected.singleOrNull()
        val open = host.openDeck
        val slide = host.shownSlide
        details = if (one == null || open == null || slide == null) {
            null
        } else {
            try {
                open.details(slide, one)
            } catch (e: SlidesException) {
                host.report(e)
                null
            }
        }
    }

    /** Every object of the slide, hidden ones included. */
    fun all(): List<ObjectEntry> {
        val open = host.openDeck ?: return emptyList()
        val slide = host.shownSlide ?: return emptyList()
        return try {
            open.objects(slide)
        } catch (e: SlidesException) {
            host.report(e)
            emptyList()
        }
    }

    // Dragging

    fun startMove() {
        val open = host.openDeck ?: return
        val slide = host.shownSlide ?: return
        guides = try {
            open.guides(slide, selected)
        } catch (e: SlidesException) {
            host.report(e)
            emptyList()
        }
    }

    /** The finger has moved [dx], [dy] slide points; edges within [reach] of a guide are lined up with it. */
    fun move(dx: Float, dy: Float, reach: Float) {
        val box = union(selectedLayers.map { it.rect }) ?: return
        val snapped = snap(box, dx, dy, guides, reach)
        drag = ObjectDrag.Move(snapped.dx, snapped.dy, snapped.lines)
    }

    fun resize(handle: BoxHandle, x: Float, y: Float) {
        val layer = single ?: return
        val connector = layer.kind == "connector"
        drag = ObjectDrag.Resize(
            resized(layer.rect, layer.rotation, handle, x, y, keepAspect = layer.kind == "picture" || layer.kind == MODEL_KIND, if (connector) 0f else LEAST_SIDE),
        )
    }

    fun rotate(from: Pair<Float, Float>, to: Pair<Float, Float>) {
        val layer = single ?: return
        drag = ObjectDrag.Rotate(turned(layer.rotation, layer.rect.centreX to layer.rect.centreY, from, to))
    }

    fun adjust(handle: Int, x: Float, y: Float) {
        val layer = single ?: return
        val (lx, ly) = layer.unturned(x, y)
        drag = ObjectDrag.Adjust(handle, lx - layer.rect.x, ly - layer.rect.y)
    }

    /** Whether the points of the selected custom outline are dragged instead of its box. */
    var editingPoints by mutableStateOf(false)

    /** The point of the custom outline last touched, for adding after it or taking it away. */
    var pickedPoint by mutableStateOf<OutlinePoint?>(null)
        private set

    fun pickPoint(index: Int) {
        pickedPoint = details?.points?.getOrNull(index)
    }

    fun movePoint(index: Int, x: Float, y: Float) {
        val layer = single ?: return
        val (lx, ly) = layer.unturned(x, y)
        drag = ObjectDrag.Point(index, lx - layer.rect.x, ly - layer.rect.y)
    }

    /** The sites of [layer] where they stand on the slide. */
    private fun sites(open: SlidesDeck, slide: Int, layer: LayerInfo): List<Pair<Float, Float>> =
        open.details(slide, layer.shape).connections.map { (x, y) -> layer.turned(layer.rect.x + x, layer.rect.y + y) }

    /** The end [end] of the selected connector dragged to [x], [y]; a site within [reach] of it takes it. */
    fun dragEnd(end: Int, x: Float, y: Float, reach: Float) {
        val line = single ?: return
        val open = host.openDeck ?: return
        val slide = host.shownSlide ?: return
        val over = host.shownLayers.lastOrNull {
            it.origin == LayerOrigin.SLIDE && it.shape != line.shape && it.kind != "connector" && it.kind != "group" &&
                it.kind != CONTROL_KIND && it.near(x, y, reach)
        }
        val sites = try {
            over?.let { sites(open, slide, it) }.orEmpty()
        } catch (e: SlidesException) {
            host.report(e)
            emptyList()
        }
        fun away(site: Pair<Float, Float>) = hypot(site.first - x, site.second - y)
        val near = sites.indices.filter { away(sites[it]) <= reach }.minByOrNull { away(sites[it]) }
        drag = ObjectDrag.End(end, near?.let { sites[it] } ?: (x to y), sites, near?.let { Joint(over!!.shape, it) })
    }

    fun cancelDrag() {
        drag = null
    }

    /** The finger is lifted: what was dragged is made. */
    fun drop() {
        val done = drag ?: return
        drag = null
        val shapes = selected
        val one = shapes.singleOrNull()
        val op = when (done) {
            is ObjectDrag.Move -> if (done.dx == 0f && done.dy == 0f) null else ObjectOp.Move(shapes, done.dx, done.dy)
            is ObjectDrag.Resize -> one?.let { ObjectOp.Resize(it, done.to) }
            is ObjectDrag.Rotate -> if (done.by == 0f) null else ObjectOp.Rotate(shapes, done.by)
            is ObjectDrag.Adjust -> one?.let { ObjectOp.DragHandle(it, done.handle, done.x, done.y) }
            is ObjectDrag.End -> one?.let { shape ->
                val to = done.joined?.let { ConnectorEnd.Site(it) } ?: ConnectorEnd.At(done.at.first, done.at.second)
                ObjectOp.SetConnectorEnds(shape, to.takeIf { done.end == 0 }, to.takeIf { done.end == 1 })
            }
            is ObjectDrag.Point -> one?.let { shape ->
                details?.points?.getOrNull(done.index)?.let { ObjectOp.MovePoint(shape, it.copy(x = done.x, y = done.y)) }
            }
        }
        op?.let(::apply)
    }

    // Changes

    /** Makes [op] on the shown slide, and selects what it made. */
    fun apply(op: ObjectOp): Changes? {
        val slide = host.shownSlide ?: return null
        val changes = host.change(listOf(SlideEdit.Objects(slide, op))) ?: return null
        if (op.makes && changes.shapes.isNotEmpty()) select(changes.shapes) else refresh()
        return changes
    }

    private val ObjectOp.makes: Boolean
        get() = this is ObjectOp.InsertShape || this is ObjectOp.InsertDiagram || this is ObjectOp.InsertChart || this is ObjectOp.InsertTextBox || this is ObjectOp.InsertTable ||
            this is ObjectOp.InsertConnector || this is ObjectOp.InsertJoined || this is ObjectOp.Group || this is ObjectOp.Ungroup || this is ObjectOp.Merge

    /** A box for something new, in the middle of the slide. */
    fun newBox(width: Float = host.slideWidth * NEW_WIDTH, height: Float = host.slideHeight * NEW_HEIGHT): Box =
        Box((host.slideWidth - width) / 2, (host.slideHeight - height) / 2, width, height)

    fun insertChart(kind: String, stacking: ChartStacking) =
        apply(ObjectOp.InsertChart(kind, stacking, newBox(host.slideWidth * RICH_WIDTH, host.slideHeight * RICH_HEIGHT)))

    fun insertDiagram(layout: String) =
        apply(ObjectOp.InsertDiagram(layout, newBox(host.slideWidth * RICH_WIDTH, host.slideHeight * RICH_HEIGHT)))

    fun insertShape(preset: String) = apply(ObjectOp.InsertShape(preset, newBox()))

    fun insertLine() {
        val box = newBox(height = 0f)
        apply(ObjectOp.InsertConnector("straightConnector1", box.x to box.y, box.x + box.width to box.y))
    }

    /** The line that would join the two selected objects at their nearest sites, or null when either takes none. */
    fun joining(): ObjectOp.InsertJoined? {
        if (selected.size != 2) return null
        val open = host.openDeck ?: return null
        val slide = host.shownSlide ?: return null
        val layers = selected.mapNotNull(::layer)
        if (layers.size != 2) return null
        val (first, second) = try {
            layers.map { sites(open, slide, it) }
        } catch (e: SlidesException) {
            host.report(e)
            return null
        }
        val (from, to) = first.indices.flatMap { a -> second.indices.map { b -> a to b } }
            .minByOrNull { (a, b) -> hypot(first[a].first - second[b].first, first[a].second - second[b].second) } ?: return null
        return ObjectOp.InsertJoined("straightConnector1", Joint(selected[0], from), Joint(selected[1], to))
    }

    fun insertTable(rows: Int, columns: Int) =
        apply(ObjectOp.InsertTable(rows, columns, newBox(host.slideWidth * 0.8f, rows * NEW_ROW_HEIGHT)))

    fun delete() {
        val shapes = selected
        if (shapes.isEmpty()) return
        if (apply(ObjectOp.Delete(shapes)) != null) clear()
    }

    fun copy(): Boolean {
        val open = host.openDeck ?: return false
        val slide = host.shownSlide ?: return false
        if (selected.isEmpty()) return false
        return try {
            open.copyObjects(slide, selected)
            true
        } catch (e: SlidesException) {
            host.report(e)
            false
        }
    }

    fun paste(by: Pair<Float, Float>? = null) {
        val slide = host.shownSlide ?: return
        val changes = host.change(listOf(SlideEdit.Paste(slide, by))) ?: return
        if (changes.shapes.isNotEmpty()) select(changes.shapes) else refresh()
    }

    fun duplicate() {
        if (copy()) paste()
    }

    fun table(op: TableOp) {
        val shape = selected.singleOrNull() ?: return
        apply(ObjectOp.Table(shape, op))
    }

    /** Changes one part of the object's effects, keeping the others. */
    /** Changes the 3-D settings of the selected shapes. */
    fun threeD(change: ThreeDChange) {
        if (selected.isEmpty()) return
        apply(ObjectOp.SetThreeD(selected, change))
    }

    fun effects(change: (NewEffects) -> NewEffects) {
        if (selected.isEmpty()) return
        apply(ObjectOp.SetEffects(selected, change(details?.effects.asNew())))
    }
}

/** A colour read from the deck, as a change can ask for it again. */
internal fun Colour.asRef(): ColourRef = theme?.let(ColourRef::Theme) ?: ColourRef.Rgb(String.format(Locale.ROOT, "%06X", rgb))

/** The effects an object shows, as a change that sets them asks for them. */
internal fun EffectDetails?.asNew(): NewEffects = NewEffects(
    shadow = this?.shadow?.let { NewShadow(it.colour.asRef(), it.colour.transparency.toDouble(), it.blur.toDouble(), it.distance.toDouble(), it.direction.toDouble()) },
    glow = this?.glow?.let { it.first.asRef() to it.second.toDouble() },
    softEdge = this?.softEdge?.toDouble(),
    blur = this?.blur?.toDouble(),
    reflection = this?.reflection == true,
)

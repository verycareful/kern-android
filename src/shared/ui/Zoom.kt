package dev.kern.shared.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Holds a clamped zoom factor that editors multiply into their cell sizes / fonts.
 *
 * A pinch either changes [scale] as the fingers move, or, where [pinchZoom] is asked to apply it
 * on release, collects its factor in [pinch] and puts it into [scale] once, when the fingers come
 * off. While [pinch] is not 1 the editor draws its content scaled by it about [pinchOrigin], which
 * costs no layout.
 */
class ZoomState(val min: Float, val max: Float) {
    var scale by mutableFloatStateOf(1f)
        private set

    /** The factor of the pinch in progress that is not yet in [scale]; 1 when there is none. */
    var pinch by mutableFloatStateOf(1f)
        private set

    /** Where the pinch in progress started, in the coordinates of the element [pinchZoom] is on. */
    var pinchOrigin: Offset = Offset.Zero
        private set

    /** The zoom the reader sees: [scale] with the pinch in progress applied. */
    val shownScale: Float get() = scale * pinch

    /**
     * Called when a pinch ends, just before its factor goes into [scale], while the layout still
     * stands at the old scale, so the editor can read where things are and keep the place under
     * the origin where the pinch left it.
     */
    var onPinchApplied: ((factor: Float, origin: Offset) -> Unit)? = null

    fun zoomBy(factor: Float) {
        scale = (scale * factor).coerceIn(min, max)
    }

    /** Starts a pinch that is applied on release, centred on [origin]. */
    fun startPinch(origin: Offset) {
        pinchOrigin = origin
        pinch = 1f
    }

    /** Grows the pinch in progress by [factor], keeping [shownScale] within [min] and [max]. */
    fun pinchBy(factor: Float) {
        pinch = (shownScale * factor).coerceIn(min, max) / scale
    }

    /** Puts the pinch in progress into [scale]. */
    fun applyPinch() {
        val factor = pinch
        if (factor == 1f) return
        onPinchApplied?.invoke(factor, pinchOrigin)
        scale = (scale * factor).coerceIn(min, max)
        pinch = 1f
    }
}

@Composable
fun rememberZoomState(min: Float = 0.5f, max: Float = 3f): ZoomState =
    remember(min, max) { ZoomState(min, max) }

/**
 * Pinch-to-zoom. Only two-finger gestures drive the zoom (and are consumed);
 * single-finger gestures are left alone so nested scrolling keeps working. Reused
 * by every editor (grids, document page, slide canvas).
 *
 * With [applyOnRelease] the pinch is held in [ZoomState.pinch] and goes into [ZoomState.scale]
 * when fewer than two fingers are left, so the layout changes once per pinch rather than on
 * every pointer event.
 */
fun Modifier.pinchZoom(state: ZoomState, applyOnRelease: Boolean = false): Modifier = pointerInput(state, applyOnRelease) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pinching = false
        try {
            do {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } >= 2) {
                    if (applyOnRelease && !pinching) state.startPinch(event.calculateCentroid())
                    pinching = true
                    val zoom = event.calculateZoom()
                    if (zoom != 1f) {
                        if (applyOnRelease) state.pinchBy(zoom) else state.zoomBy(zoom)
                        event.changes.forEach { if (it.pressed) it.consume() }
                    }
                } else if (pinching) {
                    // A finger left on the screen scrolls the content at its new size.
                    pinching = false
                    if (applyOnRelease) state.applyPinch()
                }
            } while (event.changes.any { it.pressed })
        } finally {
            if (applyOnRelease) state.applyPinch()
        }
    }
}

/**
 * Draws the content scaled by the pinch in progress, about where it started: with
 * [pinchZoom]'s `applyOnRelease`, a pinch costs a redraw per frame and no layout until it ends.
 */
fun Modifier.pinchPreview(zoom: ZoomState): Modifier = graphicsLayer {
    val pinch = zoom.pinch
    scaleX = pinch
    scaleY = pinch
    if (pinch != 1f && size.width > 0f && size.height > 0f) {
        transformOrigin = TransformOrigin(zoom.pinchOrigin.x / size.width, zoom.pinchOrigin.y / size.height)
    }
}

/**
 * Keeps the item of [list] under a pinch where the pinch showed it once the pinch goes into the
 * layout. The list must fill the element [pinchZoom] is on, so the two share coordinates.
 *
 * Items are taken to grow with the zoom, which holds for pages. Text that [reflows] at a new size
 * grows by more, so the item is put in place again once the list has been laid out at it.
 */
@Composable
fun KeepListUnderPinch(zoom: ZoomState, list: LazyListState, reflows: Boolean) {
    val scope = rememberCoroutineScope()
    DisposableEffect(zoom, list, reflows) {
        zoom.onPinchApplied = { factor, origin ->
            val info = list.layoutInfo
            val laid = info.visibleItemsInfo.map { PinchAnchor.Laid(it.index, it.offset, it.size) }
            val anchorY = origin.y + info.viewportStartOffset
            val gap = info.mainAxisItemSpacing
            PinchAnchor.listPosition(laid, anchorY, factor, gap)?.let { list.requestScrollToItem(it.index, it.scrollOffset) }
            val under = if (reflows) PinchAnchor.under(laid, anchorY, gap) else null
            if (under != null) scope.launch {
                // The first frame composes at the new size and the second has it laid out.
                repeat(REFLOW_FRAMES) { withFrameNanos { } }
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == under.first.index } ?: return@launch
                list.scrollBy(item.offset + under.second * item.size - anchorY)
            }
        }
        onDispose { zoom.onPinchApplied = null }
    }
}

/** Frames between a pinch going into the zoom and the list standing laid out at it. */
private const val REFLOW_FRAMES = 2

/** The zoom the reader sees, while it is not 100%, the pinch in progress included. */
@Composable
fun ZoomBadge(zoom: ZoomState, hue: Color, modifier: Modifier = Modifier) {
    val shown = zoom.shownScale
    if (shown == 1f) return
    val colors = KernTheme.colors
    Box(
        modifier = modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(KernRadius.innerSmall))
            .background(colors.sunken)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(stringResource(R.string.common_zoom_percent, (shown * 100).roundToInt()), style = KernType.meta, color = hue)
    }
}

package dev.kern.shared.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The zoom a pinch holds while the fingers are down, and how it reaches the layout scale. */
class ZoomStateTest {

    private val eps = 1e-5f

    @Test
    fun aPinch_isShownWithoutChangingTheScale_untilItIsApplied() {
        val zoom = ZoomState(0.5f, 3f)
        zoom.startPinch(Offset(10f, 20f))
        zoom.pinchBy(1.5f)
        zoom.pinchBy(1.2f)
        assertEquals(1f, zoom.scale, eps)
        assertEquals(1.8f, zoom.shownScale, eps)
        zoom.applyPinch()
        assertEquals(1.8f, zoom.scale, eps)
        assertEquals(1f, zoom.pinch, eps)
    }

    @Test
    fun aPinch_staysWithinTheLimits() {
        val zoom = ZoomState(0.5f, 3f)
        zoom.zoomBy(2f)
        zoom.startPinch(Offset.Zero)
        zoom.pinchBy(4f)
        assertEquals(3f, zoom.shownScale, eps)
        zoom.pinchBy(0.01f)
        assertEquals(0.5f, zoom.shownScale, eps)
    }

    @Test
    fun applying_tellsTheEditorTheFactorAndOrigin_whileTheOldScaleStands() {
        val zoom = ZoomState(0.5f, 3f)
        var seen: Triple<Float, Offset, Float>? = null
        zoom.onPinchApplied = { factor, origin -> seen = Triple(factor, origin, zoom.scale) }
        zoom.startPinch(Offset(300f, 400f))
        zoom.pinchBy(2f)
        zoom.applyPinch()
        assertEquals(Triple(2f, Offset(300f, 400f), 1f), seen)
    }

    @Test
    fun aPinchThatChangedNothing_isNotApplied() {
        val zoom = ZoomState(0.5f, 3f)
        var seen: Float? = null
        zoom.onPinchApplied = { factor, _ -> seen = factor }
        zoom.startPinch(Offset.Zero)
        zoom.applyPinch()
        assertNull(seen)
        assertEquals(1f, zoom.scale, eps)
    }
}

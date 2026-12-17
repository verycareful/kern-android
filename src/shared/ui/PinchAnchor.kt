package dev.kern.shared.ui

/**
 * Where to scroll once a pinch, drawn as a scale about its origin while the fingers were down,
 * goes into the layout, so each page lands where the pinch showed it and nothing jumps.
 *
 * A point at distance d from the origin was drawn at d times the factor from it; after the layout
 * change the same point must be there again.
 */
internal object PinchAnchor {

    /**
     * The horizontal scroll of a page row after the pinch. The row is [viewport] wide and scrolls
     * over a page centred in it, or held at its left edge when the page is wider: [oldMax] and
     * [newMax] are the row's scroll range at the old and new page width, and [anchorX] is the
     * pinch origin in the row.
     */
    fun rowScroll(oldScroll: Int, oldMax: Int, newMax: Int, viewport: Int, anchorX: Float, factor: Float): Int {
        val oldCentre = (oldMax + viewport) / 2f
        val newCentre = (newMax + viewport) / 2f
        val target = newCentre - anchorX - (oldCentre - oldScroll - anchorX) * factor
        return Math.round(target).coerceIn(0, newMax)
    }

    /** A page as the list last laid it out: its index, the offset of its top and its height. */
    data class Laid(val index: Int, val offset: Int, val size: Int)

    /** The page to put first in the list and how far it is scrolled past, as the list takes them. */
    data class Position(val index: Int, val scrollOffset: Int)

    /**
     * The list position after the pinch. [laid] are the pages the list shows at the old scale, in
     * order; [anchorY] is the pinch origin in the list's own offsets (the same as the pages'),
     * and [gap] the space between pages, which does not scale. A page off screen before the pinch
     * is taken to be as tall as the page under the origin.
     */
    fun listPosition(laid: List<Laid>, anchorY: Float, factor: Float, gap: Int): Position? {
        val (under, fraction) = under(laid, anchorY, gap) ?: return null
        val newSize = under.size * factor
        var top = anchorY - fraction * newSize
        var index = under.index
        while (top > 0f && index > 0) {
            index -= 1
            val size = laid.firstOrNull { it.index == index }?.size?.times(factor) ?: newSize
            top -= gap + size
        }
        return Position(index, Math.round(-top).coerceAtLeast(0))
    }

    /**
     * The page under [anchorY], or the one just above it when the point falls in a gap, with how
     * far down that page the point is, as a fraction of its height.
     */
    fun under(laid: List<Laid>, anchorY: Float, gap: Int): Pair<Laid, Float>? {
        if (laid.isEmpty()) return null
        val under = laid.firstOrNull { anchorY < it.offset + it.size + gap } ?: laid.last()
        return under to ((anchorY - under.offset) / under.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    }
}

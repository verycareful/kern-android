package dev.kern.editors.pdf

/**
 * What was read of the last [pages] pages used, by page index. Reading another page past that lets
 * the one used longest ago go, so reading through a long document keeps a window of pages, not
 * every page ever shown. A page that left is read again when it is next needed.
 */
internal class PageWindow<V>(private val pages: Int) : LinkedHashMap<Int, V>(INITIAL_CAPACITY, LOAD_FACTOR, true) {

    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, V>?): Boolean = size > pages

    private companion object {
        const val INITIAL_CAPACITY = 16
        const val LOAD_FACTOR = 0.75f
    }
}

/**
 * Glyph boxes packed four floats to a glyph (left, top, right, bottom), read as a list of
 * [PageRect]s. A dense page has thousands of glyphs, and one array per line holds them in a
 * fraction of the memory of one object per glyph.
 */
internal class PackedRects(private val coords: FloatArray) : AbstractList<PageRect>(), RandomAccess {

    override val size: Int get() = coords.size / FLOATS_PER_RECT

    override fun get(index: Int): PageRect {
        val i = index * FLOATS_PER_RECT
        if (index < 0 || i >= coords.size) throw IndexOutOfBoundsException()
        return PageRect(coords[i], coords[i + 1], coords[i + 2], coords[i + 3])
    }

    companion object {
        const val FLOATS_PER_RECT = 4
    }
}

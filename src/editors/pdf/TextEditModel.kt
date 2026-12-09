package dev.kern.editors.pdf

import dev.kern.pdfbridge.PdfPageFont
import dev.kern.pdfbridge.PdfTextBlock
import dev.kern.R
import dev.kern.i18n.uiText
import dev.kern.i18n.UiText
import dev.kern.i18n.uiVerbatim

/** The rules of editing the text of a page: which block a tap means, why a block is refused, and the size of the field laid over it. */
internal object TextEditModel {

    /** What the bar says while no field is open. */
    val TAP_HINT = R.string.pdf_text_tap_hint

    /** How far, as a fraction of the page, a tap may miss a block and still mean it. */
    const val TAP_SLOP = 0.004f

    /** The share of a line's height the field's letters take. */
    private const val LETTER_FILL = 0.75f

    /** The smallest letters, in pixels, the field is set in: smaller text is not readable under a finger. */
    const val MIN_LETTER_PX = 14f

    /** The block [point] is in, and of those that hold it the smallest; null when it is in none. */
    fun blockAt(blocks: List<PdfTextBlock>, point: PagePoint): PdfTextBlock? =
        blocks.filter {
            point.x >= it.box.left - TAP_SLOP && point.x <= it.box.right + TAP_SLOP &&
                point.y >= it.box.top - TAP_SLOP && point.y <= it.box.bottom + TAP_SLOP
        }.minByOrNull { (it.box.right - it.box.left) * (it.box.bottom - it.box.top) }

    /** Why the engine refuses to change a block, as the user is told it; [reason] is the engine's name for it. */
    fun refusal(reason: String?): UiText = when (reason) {
        "NoGlyphs" -> uiText(R.string.pdf_refusal_no_glyphs)
        "NoSize" -> uiText(R.string.pdf_refusal_no_size)
        "NotOnPage" -> uiText(R.string.pdf_refusal_not_on_page)
        "Type3Font" -> uiText(R.string.pdf_refusal_type3)
        "VerticalWriting" -> uiText(R.string.pdf_refusal_vertical)
        "TaggedFormContent" -> uiText(R.string.pdf_refusal_tagged_form)
        "ClippingRenderMode" -> uiText(R.string.pdf_refusal_clipping)
        "SplitAcrossStreams", "StraddlesStreams", "UnterminatedTextObject", "StateChangedBeforeEnd" ->
            uiText(R.string.pdf_refusal_structure)
        null -> uiText(R.string.pdf_refusal_unknown)
        else -> uiText(R.string.pdf_refusal_other, uiVerbatim(reason))
    }

    /** The size, in pixels, to set the letters of a field in, for a block [boxHeightPx] tall that holds [lines] lines. */
    fun letterPx(boxHeightPx: Float, lines: Int): Float =
        (boxHeightPx / lines.coerceAtLeast(1) * LETTER_FILL).coerceAtLeast(MIN_LETTER_PX)

    private val NO_GLYPH = Regex("has no glyph for (U\\+[0-9A-Fa-f]+)")

    /** What to tell the user when the engine says no font it has holds a letter of the new text; null for any other failure. */
    fun missingLetter(engineMessage: String?): UiText? =
        NO_GLYPH.find(engineMessage.orEmpty())?.let { uiText(R.string.pdf_missing_letter, uiVerbatim(it.groupValues[1])) }

    /** What to tell the user at the start of changing text when the engine has no system fonts to set text in. */
    fun fontsProblemMessage(reason: UiText): UiText = uiText(R.string.pdf_fonts_problem, reason)

    /** The narrowest box new text is given, as a fraction of the page width, unless the page edge is nearer. */
    const val MIN_NEW_WIDTH = 0.1f

    /** The margin, as a fraction of the page width, new text keeps from the right edge of a page with no text. */
    const val EMPTY_PAGE_MARGIN = 0.08f

    /** How near, as a fraction of the page width, a dragged width comes to a block's width before it takes that width. */
    const val WIDTH_SNAP = 0.012f

    /** The size new text on a page with no text is set in, in points, until the user picks another. */
    const val EMPTY_PAGE_SIZE = 12.0

    /** The sizes, in points, the user can set new text in. */
    val SIZES = listOf(8.0, 9.0, 10.0, 11.0, 12.0, 14.0, 16.0, 18.0, 20.0, 24.0, 28.0, 36.0)

    /**
     * How wide a box of new text starting at [x] is when the user has not set it: to the right edge of the page's
     * text, which is as far right as any block reaches. When [x] is at or past that edge, or the page has no text,
     * the box runs to a right margin as wide as the page's left margin.
     */
    fun columnWidth(blocks: List<PdfTextBlock>, x: Float): Float {
        val textRight = blocks.maxOfOrNull { it.box.right }
        val right = textRight?.takeIf { it - x >= MIN_NEW_WIDTH }
            ?: (1f - (blocks.minOfOrNull { it.box.left } ?: EMPTY_PAGE_MARGIN))
        return fit(right - x, x)
    }

    /**
     * The width a box at [x] dragged to [width] takes: the width of a block of the page when it is within
     * [WIDTH_SNAP] of one (the nearest), so new text can line up with the page's columns; otherwise [width].
     * It always stays on the page.
     */
    fun snapWidth(width: Float, x: Float, blocks: List<PdfTextBlock>): Float {
        val snapped = blocks.map { it.box.right - it.box.left }
            .filter { kotlin.math.abs(it - width) <= WIDTH_SNAP && x + it <= 1f }
            .minByOrNull { kotlin.math.abs(it - width) }
        return fit(snapped ?: width, x)
    }

    /** A box width or left edge within this, as a fraction of the page width, of the block's own is the block's own: nothing to send. */
    const val BOX_EPSILON = 0.001f

    /** [left] for a box [width] wide, kept on the page: the box moves with its width and never off either edge. */
    fun clampLeft(left: Float, width: Float): Float = left.coerceIn(0f, maxOf(0f, 1f - width))

    /** [value] as the user set it, or null when it is [original] (to [BOX_EPSILON]): a box that was not changed sends nothing. */
    fun changedOrNull(value: Float, original: Float): Float? = value.takeIf { kotlin.math.abs(it - original) >= BOX_EPSILON }

    private fun fit(width: Float, x: Float): Float {
        val room = 1f - x
        return width.coerceAtLeast(minOf(MIN_NEW_WIDTH, room)).coerceAtMost(room)
    }

    /** A font's name as the user is shown it: a subset's six-letter tag (`ABCDEF+`) is left off. */
    fun fontName(font: String): String = SUBSET_TAG.replaceFirst(font, "")

    /** A size in points as the user is shown it: `11 pt`, or `10.5 pt` for a size that is not whole. */
    fun sizeLabel(size: Double): UiText {
        val tenths = kotlin.math.round(size * 10).toLong()
        return if (tenths % 10 == 0L) uiText(R.string.fmt_font_size_pt, (tenths / 10).toInt()) else uiText(R.string.fmt_font_size_pt_decimal, tenths / 10.0)
    }

    /** The label of the font chip: the font new text follows and its size, or the face of a page with no text. */
    fun fontLabel(font: PdfPageFont?): UiText = font?.let { uiVerbatim(fontName(it.font)) } ?: uiText(R.string.pdf_default_font)

    // A page with no text has no face to name: the engine takes the face of the device's fonts closest to
    // Helvetica, which differs between devices, so the chip says Default font.

    private val SUBSET_TAG = Regex("^[A-Z]{6}\\+")

    private val SUBSTITUTE_FONT = Regex("^substitute font used for: (.*) \\(([^()]*)\\)$")

    /**
     * The note to show for what an edit says the user should know, one line to a note. A note the engine words in a
     * way Kern does not know is shown as the engine wrote it.
     */
    fun noteFor(notes: List<String>): UiText? =
        if (notes.isEmpty()) null else UiText.Lines(notes.map(::note))

    private fun note(engineNote: String): UiText =
        SUBSTITUTE_FONT.matchEntire(engineNote)
            ?.let { uiText(R.string.pdf_note_substitute_font, uiVerbatim(it.groupValues[1]), uiVerbatim(it.groupValues[2])) }
            ?: uiVerbatim(engineNote)
}

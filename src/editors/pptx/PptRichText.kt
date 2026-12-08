package dev.kern.editors.pptx

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Bridges POI [PptDocument.ShapeRun] models to Compose rich-text editing in PowerPoint slides.
 */
object PptRichText {

    /** Marks a newline that breaks a line inside a paragraph, see [PptDocument.ShapeRun.lineBreak]. */
    private const val LineBreakTag = "lineBreak"

    /** A zero width space: gives a line with no text its height. Only ever shown, never saved. */
    private const val FILLER = "\u200B"

    /** How text typed into an empty shape looks: nothing in the shape's text can say. */
    data class Opening(
        val style: PptDocument.RunStyle = PptDocument.RunStyle(),
        val align: TextAlign? = null,
        val rightToLeft: Boolean = false,
    )

    /** A paragraph's alignment and direction, each null where the text states none. */
    private class Look(val align: TextAlign?, val rightToLeft: Boolean?)

    /**
     * Styled text from runs, with one paragraph style per paragraph from [alignments]
     * and [rightToLeft] (one entry per paragraph, in order; null for a paragraph with no
     * alignment). A paragraph's range includes its trailing newline, which is what keeps
     * Compose from treating the newline as a paragraph of its own.
     */
    fun toAnnotated(
        runs: List<PptDocument.ShapeRun>,
        alignments: List<TextAlign?> = emptyList(),
        rightToLeft: List<Boolean?> = emptyList(),
    ): AnnotatedString {
        val text = buildAnnotatedString {
            for (run in runs) {
                val start = length
                append(run.text)
                val span = spanOf(run.style)
                if (span != SpanStyle()) addStyle(span, start, length)
                run.style.fontFamily?.let { addStringAnnotation("fontFamily", it, start, length) }
                if (run.lineBreak) addStringAnnotation(LineBreakTag, "", start, length)
            }
        }
        return withLooks(text, List(paragraphRanges(text).size) { Look(alignments.getOrNull(it), rightToLeft.getOrNull(it)) })
    }

    /**
     * [text] as the slide draws it, in a field whose own font size is close to nothing.
     *
     * Compose lays out each paragraph by itself, and Android ends one that closes with a newline with
     * an empty line in the field's size. So that size is tiny, and [defaultSize] is given here to the
     * text that names none. Where the caret stands on such an empty line, after the last newline or in
     * an empty shape, [FILLER] follows the text and makes the line as high as what is typed there.
     */
    fun forDisplay(text: AnnotatedString, opening: Opening, defaultSize: TextUnit): AnnotatedString = buildAnnotatedString {
        val filled = text.isEmpty() || text.text.last() == '\n'
        append(text.text)
        if (filled) append(FILLER)
        // First, so that the sizes of the runs win over it.
        addStyle(SpanStyle(fontSize = defaultSize), 0, length)
        for (span in text.spanStyles) addStyle(span.item, span.start, span.end)
        val last = text.paragraphStyles.maxByOrNull { it.end }
        // A line break leaves the caret in the same paragraph, a paragraph end in a new one like it.
        val sameParagraph = filled && last != null && text.getStringAnnotations(LineBreakTag, text.length - 1, text.length).isNotEmpty()
        for (paragraph in text.paragraphStyles) {
            addStyle(paragraph.item, paragraph.start, if (sameParagraph && paragraph === last) length else paragraph.end)
        }
        if (filled) {
            val style = if (text.isEmpty()) opening.style else toRuns(text).last().style
            addStyle(spanOf(style), text.length, length)
            if (!sameParagraph) addStyle(last?.item ?: paragraphStyleOf(Look(opening.align, opening.rightToLeft)), text.length, length)
        }
    }

    /**
     * A table cell's text, each paragraph on its own side and in its own direction. The paragraph
     * styles alone separate the lines: a newline as well would draw an empty one.
     */
    fun cellText(cell: List<PptDocument.CellParagraph>): AnnotatedString = buildAnnotatedString {
        for (paragraph in cell) {
            val start = length
            append(paragraph.text.ifEmpty { FILLER })
            addStyle(paragraphStyleOf(Look(fromOoxmlAlign(paragraph.look.alignment), paragraph.look.rightToLeft)), start, length)
        }
    }

    /**
     * The direction is always stated: Compose gives a paragraph without one the direction of the
     * app's layout, and a slide reads the same in every app language.
     */
    private fun paragraphStyleOf(look: Look) = ParagraphStyle(
        textAlign = look.align ?: TextAlign.Unspecified,
        textDirection = directionOf(look.rightToLeft ?: false),
    )

    fun directionOf(rightToLeft: Boolean): TextDirection = if (rightToLeft) TextDirection.Rtl else TextDirection.Ltr

    /**
     * [text] with its paragraph styles replaced by [looks], one per paragraph.
     * The span styles and the string annotations carry over: a run's font name lives
     * in an annotation, since a SpanStyle holds only the Compose font it maps to.
     */
    private fun withLooks(text: AnnotatedString, looks: List<Look>): AnnotatedString =
        buildAnnotatedString {
            append(text.text)
            for (span in text.spanStyles) addStyle(span.item, span.start, span.end)
            for (note in text.getStringAnnotations(0, text.length)) {
                addStringAnnotation(note.tag, note.item, note.start, note.end)
            }
            paragraphRanges(text).forEachIndexed { i, range ->
                if (range.last >= range.first) addStyle(paragraphStyleOf(looks[i]), range.first, range.last + 1)
            }
        }

    /** Each paragraph's character range, the trailing newline included; may be empty. */
    private fun paragraphRanges(text: AnnotatedString): List<IntRange> {
        val breaks = text.getStringAnnotations(LineBreakTag, 0, text.length)
        val out = ArrayList<IntRange>()
        var start = 0
        text.text.forEachIndexed { i, char ->
            if (char == '\n' && breaks.none { i >= it.start && i < it.end }) {
                out += start..i
                start = i + 1
            }
        }
        out += start until text.length
        return out
    }

    /** The alignment of each paragraph of [text], null where none is set. */
    fun paragraphAlignments(text: AnnotatedString): List<TextAlign?> =
        paragraphLooks(text).map { it.align }

    /** Whether each paragraph of [text] reads from right to left, null for an empty last one. */
    fun paragraphDirections(text: AnnotatedString): List<Boolean?> = paragraphLooks(text).map { it.rightToLeft }

    private fun paragraphLooks(text: AnnotatedString): List<Look> = paragraphRanges(text).map { lookAt(text, it.first) }

    /** The alignment of the paragraph the caret or the start of the selection is in. */
    fun alignmentAtCaret(value: TextFieldValue): TextAlign? =
        lookAt(value.annotatedString, paragraphRanges(value.annotatedString).last { it.first <= value.selection.min }.first).align

    private fun lookAt(text: AnnotatedString, offset: Int): Look {
        val style = text.paragraphStyles
            .firstOrNull { offset >= it.start && (offset < it.end || (it.start == it.end && offset == it.start)) }?.item
        return Look(
            align = style?.textAlign?.takeIf { it != TextAlign.Unspecified },
            rightToLeft = style?.textDirection?.takeIf { it != TextDirection.Unspecified }?.let { it == TextDirection.Rtl },
        )
    }

    /** Aligns every paragraph that the selection touches. */
    fun alignParagraphs(value: TextFieldValue, align: TextAlign): TextFieldValue {
        val text = value.annotatedString
        val selection = value.selection
        val ranges = paragraphRanges(text)
        val current = paragraphLooks(text)
        val updated = ranges.mapIndexed { i, range ->
            // A paragraph is touched when the selection covers some of it, and a collapsed
            // caret touches the paragraph it sits in, including an empty last one.
            val touched = if (selection.collapsed) {
                selection.start >= range.first && (selection.start <= range.last || i == ranges.lastIndex)
            } else {
                selection.min <= range.last && selection.max > range.first
            }
            if (touched) Look(align, current[i].rightToLeft) else current[i]
        }
        return value.copy(annotatedString = withLooks(text, updated))
    }

    fun toOoxmlAlign(align: TextAlign?): String? = when (align) {
        TextAlign.Center -> "ctr"
        TextAlign.Right, TextAlign.End -> "r"
        TextAlign.Justify -> "just"
        TextAlign.Left, TextAlign.Start -> "l"
        else -> null
    }

    fun fromOoxmlAlign(token: String?): TextAlign? = when (token) {
        "ctr" -> TextAlign.Center
        "r" -> TextAlign.Right
        "just", "justLow", "dist", "thaiDist" -> TextAlign.Justify
        "l" -> TextAlign.Left
        else -> null
    }

    fun toRuns(text: AnnotatedString): List<PptDocument.ShapeRun> {
        if (text.text.isEmpty()) return listOf(PptDocument.ShapeRun(""))
        val bounds = sortedSetOf(0, text.text.length)
        text.spanStyles.forEach { bounds.add(it.start); bounds.add(it.end) }
        val breaks = text.getStringAnnotations(LineBreakTag, 0, text.length)
        breaks.forEach { bounds.add(it.start); bounds.add(it.end) }
        val points = bounds.filter { it in 0..text.text.length }.toList()
        val out = ArrayList<PptDocument.ShapeRun>()
        for (i in 0 until points.size - 1) {
            val s = points[i]
            val e = points[i + 1]
            if (e <= s) continue
            val spans = text.spanStyles.filter { it.start <= s && it.end >= e }.map { it.item }
            val fontFamily = text.getStringAnnotations("fontFamily", s, e).firstOrNull()?.item
            val part = text.text.substring(s, e)
            // Replacing a line break with other text leaves the mark on that text.
            val lineBreak = part.all { it == '\n' } && breaks.any { it.start <= s && it.end >= e }
            out.add(PptDocument.ShapeRun(part, styleOf(spans, fontFamily), lineBreak))
        }
        return collapse(out)
    }

    /**
     * The styled text after an edit the text field reported as plain text.
     *
     * The legacy `BasicTextField` keeps its buffer as a plain string and hands back
     * `AnnotatedString(toString())` on every edit, so each keystroke arrives with no
     * spans at all. Taking that value as the new text would strip the whole shape of
     * its formatting one character at a time. Instead the edit is located as the
     * region between the longest common prefix and suffix of [before] and [after],
     * the untouched text keeps its runs, and the inserted text takes the style of
     * the character before it, as a word processor does, transformed by [pending] if
     * a formatting command is waiting for the next keystroke. Text typed into an empty
     * shape takes the style, alignment and direction of [opening].
     */
    fun mergeEdit(
        before: AnnotatedString,
        after: String,
        opening: Opening = Opening(),
        pending: ((PptDocument.RunStyle) -> PptDocument.RunStyle)? = null,
    ): AnnotatedString {
        val old = before.text
        if (old == after) return before
        var prefix = 0
        val maxPrefix = minOf(old.length, after.length)
        while (prefix < maxPrefix && old[prefix] == after[prefix]) prefix++
        var suffix = 0
        val maxSuffix = minOf(old.length, after.length) - prefix
        while (suffix < maxSuffix && old[old.length - 1 - suffix] == after[after.length - 1 - suffix]) suffix++

        val runs = toRuns(before)
        val inserted = after.substring(prefix, after.length - suffix)
        val kept = ArrayList<PptDocument.ShapeRun>()
        kept += sliceRuns(runs, 0, prefix)
        if (inserted.isNotEmpty()) {
            val base = if (old.isEmpty()) opening.style else styleAtOffset(runs, if (prefix > 0) prefix - 1 else 0)
            kept += PptDocument.ShapeRun(inserted, pending?.invoke(base) ?: base)
        }
        kept += sliceRuns(runs, old.length - suffix, old.length)
        // Each new paragraph keeps the alignment and direction of the old character its first
        // character came from; a paragraph born inside the insertion takes the one
        // before the edit, which is what pressing Enter does in any editor.
        val shift = after.length - old.length
        val merged = toAnnotated(collapse(kept))
        val looks = paragraphRanges(merged).map { range ->
            if (old.isEmpty()) return@map Look(opening.align, opening.rightToLeft)
            val start = range.first
            val oldIndex = when {
                start < prefix -> start
                start >= after.length - suffix -> start - shift
                else -> (prefix - 1).coerceAtLeast(0)
            }
            lookAt(before, oldIndex.coerceIn(0, old.length))
        }
        return withLooks(merged, looks)
    }

    /** The runs covering [from, to) of the text the runs spell out, cut at the ends. */
    private fun sliceRuns(runs: List<PptDocument.ShapeRun>, from: Int, to: Int): List<PptDocument.ShapeRun> {
        if (to <= from) return emptyList()
        val out = ArrayList<PptDocument.ShapeRun>()
        var pos = 0
        for (run in runs) {
            val start = pos
            val end = pos + run.text.length
            pos = end
            if (end <= from || start >= to) continue
            out += run.copy(text = run.text.substring(maxOf(from, start) - start, minOf(to, end) - start))
        }
        return out
    }

    /** The style of the character at [offset], or of the last run when past the end. */
    private fun styleAtOffset(runs: List<PptDocument.ShapeRun>, offset: Int): PptDocument.RunStyle {
        var pos = 0
        for (run in runs) {
            val end = pos + run.text.length
            if (offset < end) return run.style
            pos = end
        }
        return runs.lastOrNull()?.style ?: PptDocument.RunStyle()
    }

    /**
     * The range a formatting command applies to when nothing is highlighted: the word
     * around the caret, or null when the caret sits at a boundary, where the command
     * should wait for the next keystroke instead.
     */
    fun wordAt(text: String, offset: Int): IntRange? {
        fun inWord(i: Int) = i in text.indices && (text[i].isLetterOrDigit() || text[i] == '\'')
        if (!inWord(offset - 1) || !inWord(offset)) return null
        var start = offset
        while (inWord(start - 1)) start--
        var end = offset
        while (inWord(end)) end++
        return start until end
    }

    /** Restyles [from, to) of the text. */
    fun restyleRange(
        value: TextFieldValue,
        from: Int,
        to: Int,
        transform: (PptDocument.RunStyle) -> PptDocument.RunStyle,
    ): TextFieldValue {
        val restyled = reStyleRange(toRuns(value.annotatedString), from, to, transform)
        return value.copy(annotatedString = withLooks(toAnnotated(restyled), paragraphLooks(value.annotatedString)))
    }

    fun styleAt(value: TextFieldValue): PptDocument.RunStyle {
        val runs = toRuns(value.annotatedString)
        val sel = value.selection
        val at = if (sel.collapsed) (sel.start - 1).coerceAtLeast(0) else sel.min
        var pos = 0
        for (run in runs) {
            val end = pos + run.text.length
            if (at < end) return run.style
            pos = end
        }
        return runs.lastOrNull()?.style ?: PptDocument.RunStyle()
    }

    private fun spanOf(s: PptDocument.RunStyle): SpanStyle {
        val decorations = buildList {
            if (s.underline) add(TextDecoration.Underline)
        }
        // A deck's actual typeface cannot be reproduced without shipping it, so each
        // family is mapped to the closest generic Android provides. The original name is
        // kept as a string annotation and written back on save, so another application
        // still opens the file in Calibri or whatever it was authored in.
        val composeFont = when (s.fontFamily?.lowercase()) {
            "times new roman", "times", "georgia", "garamond", "cambria", "palatino",
            "book antiqua", "constantia", "serif" -> FontFamily.Serif

            "courier new", "courier", "consolas", "lucida console", "monaco", "menlo",
            "monospace" -> FontFamily.Monospace

            null -> null
            else -> FontFamily.SansSerif
        }
        return SpanStyle(
            fontWeight = if (s.bold) FontWeight.Bold else null,
            fontStyle = if (s.italic) FontStyle.Italic else null,
            textDecoration = if (decorations.isNotEmpty()) TextDecoration.combine(decorations) else null,
            fontSize = s.sizePt?.let { it.sp } ?: androidx.compose.ui.unit.TextUnit.Unspecified,
            color = parseHexColor(s.colorHex) ?: Color.Unspecified,
            fontFamily = composeFont,
        )
    }

    private fun styleOf(spans: List<SpanStyle>, fontFamily: String? = null): PptDocument.RunStyle {
        var bold = false
        var italic = false
        var underline = false
        var size: Float? = null
        var colorHex: String? = null

        for (span in spans) {
            if (span.fontWeight == FontWeight.Bold) bold = true
            if (span.fontStyle == FontStyle.Italic) italic = true
            val dec = span.textDecoration
            if (dec != null && dec.contains(TextDecoration.Underline)) underline = true
            if (span.fontSize.isSp) size = span.fontSize.value
            if (span.color != Color.Unspecified) colorHex = colorToHex(span.color)
        }
        return PptDocument.RunStyle(
            bold = bold,
            italic = italic,
            underline = underline,
            sizePt = size,
            colorHex = colorHex,
            fontFamily = fontFamily,
        )
    }

    private fun reStyleRange(
        runs: List<PptDocument.ShapeRun>,
        from: Int,
        to: Int,
        transform: (PptDocument.RunStyle) -> PptDocument.RunStyle,
    ): List<PptDocument.ShapeRun> {
        val out = ArrayList<PptDocument.ShapeRun>()
        var pos = 0
        for (run in runs) {
            val rLen = run.text.length
            val rFrom = pos
            val rTo = pos + rLen
            pos = rTo

            if (rTo <= from || rFrom >= to) {
                out.add(run)
                continue
            }

            val oStart = maxOf(rFrom, from) - rFrom
            val oEnd = minOf(rTo, to) - rFrom

            if (oStart > 0) {
                out.add(run.copy(text = run.text.substring(0, oStart)))
            }
            out.add(
                run.copy(
                    text = run.text.substring(oStart, oEnd),
                    style = transform(run.style),
                ),
            )
            if (oEnd < rLen) {
                out.add(run.copy(text = run.text.substring(oEnd)))
            }
        }
        return collapse(out)
    }

    private fun collapse(runs: List<PptDocument.ShapeRun>): List<PptDocument.ShapeRun> {
        val out = ArrayList<PptDocument.ShapeRun>()
        for (run in runs) {
            if (run.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.style == run.style && last.lineBreak == run.lineBreak) {
                out[out.lastIndex] = last.copy(text = last.text + run.text)
            } else {
                out.add(run)
            }
        }
        return out
    }

    private fun parseHexColor(hex: String?): Color? {
        if (hex == null) return null
        val clean = hex.removePrefix("#")
        val parsed = clean.toLongOrNull(16) ?: return null
        return if (clean.length <= 6) Color(0xFF000000 or parsed) else Color(parsed)
    }

    private fun colorToHex(color: Color): String {
        val argb = color.toArgb()
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val a = (argb ushr 24) and 0xFF
        // Alpha comes first, and only when there is some: see PptDocument.SolidFill.
        return if (a == 0xFF) String.format("#%02X%02X%02X", r, g, b) else String.format("#%02X%02X%02X%02X", a, r, g, b)
    }
}

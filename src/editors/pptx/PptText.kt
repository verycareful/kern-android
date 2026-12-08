package dev.kern.editors.pptx

import dev.kern.shared.text.TextDifference.codePoints
import dev.kern.shared.text.TextDifference.commonTokens
import org.apache.poi.ooxml.util.POIXMLUnits
import org.apache.poi.sl.usermodel.TextParagraph
import org.apache.poi.xslf.model.ParagraphPropertyFetcher
import org.apache.poi.xslf.usermodel.XSLFTextParagraph
import org.apache.poi.xslf.usermodel.XSLFTextRun
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.openxmlformats.schemas.drawingml.x2006.main.CTRegularTextRun
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextField
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextLineBreak
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import org.w3c.dom.Element
import org.w3c.dom.Node
import kotlin.math.roundToInt

/**
 * The text of a slide's shapes as the editor sees it, and the way back.
 *
 * [read] and [write] walk the same characters: what one shows at an offset is what the other
 * changes there. A write touches only the characters that were typed, removed or restyled; every
 * other element (links, line breaks, fields, formulas, formatting Kern does not model) stays as
 * the file has it.
 */
internal object PptText {

    /** What the editor shows of a shape's text. [opening] is the style of text typed into it when it is empty. */
    class Content(
        val runs: List<PptDocument.ShapeRun>,
        val alignments: List<String?>,
        val rightToLeft: List<Boolean>,
        val opening: PptDocument.RunStyle,
    )

    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private const val PARAGRAPH_END = "\n"
    private const val LINE_BREAK = "\u000B"

    private const val FULL_PERCENT = 100_000
    private const val OPAQUE = 0xFF

    /** The fills a run can have; it has at most one. */
    private val FILLS = setOf("noFill", "solidFill", "gradFill", "blipFill", "pattFill", "grpFill")

    private val LINKS = setOf("hlinkClick", "hlinkMouseOver")

    /** What the schema puts before a run's fill, and before its `latin` font. */
    private val BEFORE_FILL = setOf("ln")
    private val BEFORE_LATIN =
        BEFORE_FILL + FILLS + setOf("effectLst", "effectDag", "highlight", "uLnTx", "uLn", "uFillTx", "uFill")

    /** An `a:r`, `a:br` or `a:fld`, with the style it is shown in. */
    private class Run(val element: Element, val style: PptDocument.RunStyle) {
        val isBreak = isDrawing(element, "br")
        val isField = isDrawing(element, "fld")

        /** The run's properties as the file has them, for the runs split off it. */
        val properties: Element? = child(element, "rPr")?.let { it.cloneNode(true) as Element }

        /** What the run links to; runs with the same target side by side are one link. */
        val link: String? = properties?.let { child(it, "hlinkClick") }
            ?.let { it.getAttributeNS(R, "id") + " " + it.getAttribute("action") }

        val text: String = if (isBreak) "" else child(element, "t")?.let(::textOf).orEmpty()
    }

    private class Paragraph(
        val element: Element,
        val runs: List<Run>,
        val look: PptDocument.ParagraphLook,
        /** The style of text typed into the paragraph when it is empty. */
        val emptyStyle: PptDocument.RunStyle,
    ) {
        val opening: PptDocument.RunStyle
            get() = runs.firstOrNull { it.isBreak || it.text.isNotEmpty() }?.style ?: emptyStyle
    }

    /** One character of the file's text. [run] is null for the end of a paragraph. */
    private class Atom(val key: String, val raw: String, val paragraph: Int, val run: Run?)

    private class Token(val key: String, val style: PptDocument.RunStyle)

    private sealed interface Item

    /** An element the text does not show, carried along. */
    private class Carried(val element: Element) : Item

    /** A character of the saved text: [atom] is its index in the file, or null when it was typed. */
    private class Piece(
        val run: Run?,
        val raw: String,
        val style: PptDocument.RunStyle,
        val atom: Int? = null,
        val keepsLink: Boolean = true,
    ) : Item

    /** A paragraph of the saved text; [source] is the paragraph whose properties it has. */
    private class Output(var source: Int) {
        val first = source
        val items = ArrayList<Item>()
    }

    fun read(shape: XSLFTextShape, theme: PptTheme?): Content {
        val paragraphs = paragraphsOf(shape, theme)
        val runs = ArrayList<PptDocument.ShapeRun>()
        paragraphs.forEachIndexed { index, paragraph ->
            // A paragraph end has the style of the text after it, which is the style of
            // what is typed at the start of that paragraph.
            if (index > 0) runs.add(PptDocument.ShapeRun("\n", paragraph.opening))
            for (run in paragraph.runs) {
                when {
                    run.isBreak -> runs.add(PptDocument.ShapeRun("\n", run.style, lineBreak = true))
                    run.text.isNotEmpty() -> runs.add(PptDocument.ShapeRun(shown(run.text), run.style))
                }
            }
        }
        return Content(runs, paragraphs.map { it.look.alignment }, paragraphs.map { it.look.rightToLeft }, paragraphs.first().opening)
    }

    /**
     * Makes [shape] read as [runs]. [alignments] gives the alignment of each paragraph as its
     * OOXML token and [rightToLeft] its direction; null, or what the paragraph already has,
     * leaves it as it is.
     */
    fun write(
        shape: XSLFTextShape,
        runs: List<PptDocument.ShapeRun>,
        alignments: List<String?>,
        rightToLeft: List<Boolean?>,
        theme: PptTheme?,
    ) {
        // A shape that was never given a text body does not need one to hold no text.
        if (shape.textParagraphs.isEmpty() && runs.all { it.text.isEmpty() }) return
        val paragraphs = paragraphsOf(shape, theme)
        val atoms = ArrayList<Atom>()
        // Elements with no characters, by the atom they stand before.
        val carried = HashMap<Int, MutableList<Element>>()
        paragraphs.forEachIndexed { index, paragraph ->
            if (index > 0) atoms.add(Atom(PARAGRAPH_END, "", index - 1, null))
            val runOf = paragraph.runs.associateBy { it.element }
            for (element in contentOf(paragraph.element)) {
                val run = runOf[element]
                when {
                    run != null && run.isBreak -> atoms.add(Atom(LINE_BREAK, "", index, run))
                    run != null && run.text.isNotEmpty() ->
                        for (raw in codePoints(run.text)) atoms.add(Atom(shown(raw), raw, index, run))
                    else -> carried.getOrPut(atoms.size) { ArrayList() }.add(element)
                }
            }
        }
        val tokens = runs.flatMap { run ->
            codePoints(run.text).map { Token(if (it == "\n" && run.lineBreak) LINE_BREAK else it, run.style) }
        }
        val kept = wholeParagraphs(atoms, commonTokens(atoms.map { it.key }, tokens.map { it.key }))

        val outputs = assemble(paragraphs, atoms, carried, tokens, kept)
        render(paragraphs, atoms, outputs, fontScaleOf(shape))
        outputs.forEachIndexed { index, (output, element) ->
            val look = paragraphs[output.source].look
            val alignment = alignments.getOrNull(index)?.takeIf { it != look.alignment }
            val direction = rightToLeft.getOrNull(index)?.takeIf { it != look.rightToLeft }
            if (alignment == null && direction == null) return@forEachIndexed
            val properties = child(element, "pPr")
                ?: create(element, "pPr").also { element.insertBefore(it, element.firstChild) }
            alignment?.let { properties.setAttribute("algn", it) }
            direction?.let { properties.setAttribute("rtl", if (it) "1" else "0") }
        }
    }

    /**
     * [kept] with each deletion moved, where the text allows it, to end with a paragraph end.
     * Deleting the second of `Ta`, `Tb`, `Tc` reads the same as deleting `b`, the paragraph end
     * and `T`, which would leave `Tc` with the properties of the paragraph that was deleted.
     */
    private fun wholeParagraphs(atoms: List<Atom>, kept: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val out = kept.toMutableList()
        for (i in 1 until out.size) {
            val (nextOld, nextNew) = out[i]
            if (nextNew != out[i - 1].second + 1) continue
            val start = out[i - 1].first + 1
            if ((start until nextOld).none { atoms[it].run == null }) continue
            var shift = 0
            while (atoms[nextOld - 1 - shift].run != null) {
                val at = i - 1 - shift
                val contiguous = at >= 0 && out[at].first == start - 1 - shift
                if (!contiguous || atoms[start - 1 - shift].key != atoms[nextOld - 1 - shift].key) {
                    shift = 0
                    break
                }
                shift++
            }
            for (s in 0 until shift) out[i - 1 - s] = (nextOld - 1 - s) to out[i - 1 - s].second
        }
        return out
    }

    /** The paragraphs of the new text, each with the element it is written to. */
    private fun assemble(
        paragraphs: List<Paragraph>,
        atoms: List<Atom>,
        carried: Map<Int, List<Element>>,
        tokens: List<Token>,
        kept: List<Pair<Int, Int>>,
    ): List<Pair<Output, Element>> {
        val outputs = arrayListOf(Output(0))
        fun carry(index: Int) = carried[index]?.forEach { outputs.last().items.add(Carried(it)) }

        fun type(typed: IntRange, removed: IntRange) {
            if (typed.isEmpty()) return
            val replaced = removed.firstNotNullOfOrNull { atoms[it].run }
            val previous = atoms.getOrNull(removed.first - 1)?.run
            val next = atoms.getOrNull(removed.last + 1)?.run
            // A replacement goes where the text it replaces was, inside a link or not. Text
            // typed at either end of a link is not part of it.
            val run = replaced ?: previous ?: next
            val keepsLink = replaced != null || run?.link == null || (previous != null && previous.link == next?.link)
            for (index in typed) {
                val token = tokens[index]
                if (token.key == PARAGRAPH_END) {
                    outputs.add(Output(outputs.last().source))
                } else {
                    outputs.last().items.add(Piece(run, token.key, token.style, keepsLink = keepsLink))
                }
            }
        }

        var oldAt = 0
        var newAt = 0
        for ((oldKept, newKept) in kept + (atoms.size to tokens.size)) {
            type(newAt until newKept, oldAt until oldKept)
            for (index in oldAt until oldKept) {
                carry(index)
                // A removed paragraph end joins two paragraphs. The first one's properties
                // stay, unless nothing of it is left.
                if (atoms[index].run == null && outputs.last().items.isEmpty()) {
                    outputs.last().source = atoms[index].paragraph + 1
                }
            }
            carry(oldKept)
            atoms.getOrNull(oldKept)?.let { atom ->
                if (atom.run == null) {
                    outputs.add(Output(atom.paragraph + 1))
                } else {
                    outputs.last().items.add(Piece(atom.run, atom.raw, tokens[newKept].style, atom = oldKept))
                }
            }
            oldAt = oldKept + 1
            newAt = newKept + 1
        }
        for (output in outputs) if (output.items.isEmpty()) output.source = output.first

        val used = HashSet<Int>()
        return outputs.map { output ->
            val source = paragraphs[output.source].element
            output to if (used.add(output.source)) source else shellOf(source)
        }
    }

    /** Puts every output's items into its element, and the elements in order into the shape. */
    private fun render(
        paragraphs: List<Paragraph>,
        atoms: List<Atom>,
        outputs: List<Pair<Output, Element>>,
        fontScale: Float,
    ) {
        val fieldLength = atoms.mapNotNull { it.run }.filter { it.isField }.groupingBy { it }.eachCount()
        val reused = HashSet<Run>()
        val contents = outputs.map { (output, element) ->
            contentOf(output, element, paragraphs[output.source], fieldLength, reused, fontScale)
        }
        val body = paragraphs.first().element.parentNode
        val elements = outputs.map { it.second }
        for (paragraph in paragraphs) if (elements.none { it === paragraph.element }) body.removeChild(paragraph.element)
        outputs.forEachIndexed { index, (output, element) ->
            val content = contents[index]
            val current = contentOf(element)
            if (current.size != content.size || current.indices.any { current[it] !== content[it] }) {
                for (old in current) element.removeChild(old)
                val end = child(element, "endParaRPr") ?: emptyParagraphEnd(element, paragraphs[output.source], content)
                for (new in content) {
                    new.parentNode?.removeChild(new)
                    element.insertBefore(new, end)
                }
            }
            // Only a paragraph split off an earlier one is not in the shape yet.
            if (element.parentNode !== body) body.insertBefore(element, elements[index - 1].nextSibling)
        }
    }

    /** A paragraph left empty keeps the formatting of its last text for what is typed there next. */
    private fun emptyParagraphEnd(element: Element, source: Paragraph, content: List<Element>): Element? {
        if (content.isNotEmpty()) return null
        val properties = source.runs.lastOrNull()?.properties ?: return null
        return copyAs(properties, "endParaRPr").also {
            removeLinks(it)
            element.appendChild(it)
        }
    }

    private fun contentOf(
        output: Output,
        paragraph: Element,
        source: Paragraph,
        fieldLength: Map<Run, Int>,
        reused: MutableSet<Run>,
        fontScale: Float,
    ): List<Element> {
        val out = ArrayList<Element>()
        val items = output.items
        var at = 0
        while (at < items.size) {
            val item = items[at]
            if (item is Carried) {
                out.add(item.element)
                at++
                continue
            }
            item as Piece
            val run = item.run
            val base = run?.style ?: source.emptyStyle

            if (item.raw.isEmpty() || item.raw == LINE_BREAK) {
                val element = if (item.atom != null) run!!.element else newRun(paragraph, "br", run, source, item.keepsLink)
                restyle(element, base, item.style, fontScale)
                out.add(element)
                at++
                continue
            }

            // A field is one thing: it stays one while all of its text is there with nothing
            // typed into it, and takes a style given to any part of it. Otherwise what is left
            // is plain text, because PowerPoint computes a field's text anew.
            val length = fieldLength[run] ?: 0
            if (run != null && run.isField && item.atom != null && isWholeField(items, at, run, length)) {
                val style = (at until at + length).map { (items[it] as Piece).style }.firstOrNull { it != base } ?: base
                restyle(run.element, base, style, fontScale)
                out.add(run.element)
                at += length
                continue
            }

            val text = StringBuilder()
            while (at < items.size) {
                val piece = items[at] as? Piece ?: break
                if (piece.run !== run || piece.style != item.style || piece.keepsLink != item.keepsLink) break
                if (piece.raw.isEmpty() || piece.raw == LINE_BREAK) break
                if (piece.atom != null && piece !== item && run != null && run.isField && isWholeField(items, at, run, length)) break
                text.append(piece.raw)
                at++
            }
            val reuse = run != null && !run.isField && !run.isBreak && item.keepsLink && reused.add(run)
            val element = if (reuse) run!!.element else newRun(paragraph, "r", run, source, item.keepsLink)
            setText(element, text.toString())
            restyle(element, base, item.style, fontScale)
            out.add(element)
        }
        return out
    }

    private fun isWholeField(items: List<Item>, at: Int, field: Run, length: Int): Boolean {
        val first = (items[at] as Piece).atom ?: return false
        if (at + length > items.size) return false
        return (0 until length).all { offset ->
            val piece = items[at + offset] as? Piece
            piece != null && piece.run === field && piece.atom == first + offset
        }
    }

    // Reading the file's paragraphs

    private fun paragraphsOf(shape: XSLFTextShape, theme: PptTheme?): List<Paragraph> {
        if (shape.textParagraphs.isEmpty()) shape.addNewTextParagraph()
        return shape.textParagraphs.map { paragraph ->
            val element = paragraph.xmlObject.domNode as Element
            Paragraph(
                element = element,
                runs = paragraph.textRuns.map { Run(it.xmlObject.domNode as Element, styleOf(it, theme)) },
                look = lookOf(paragraph),
                emptyStyle = emptyStyleOf(paragraph, theme),
            )
        }
    }

    /** The style a run would have in [paragraph] with the properties saved for its end. */
    private fun emptyStyleOf(paragraph: XSLFTextParagraph, theme: PptTheme?): PptDocument.RunStyle {
        // POI resolves inherited formatting only for a run that is in the paragraph.
        val probe = paragraph.addNewTextRun()
        try {
            val xml = probe.xmlObject as CTRegularTextRun
            paragraph.xmlObject.endParaRPr?.let { xml.rPr = it }
            return styleOf(probe, theme)
        } finally {
            paragraph.removeTextRun(probe)
        }
    }

    private fun styleOf(run: XSLFTextRun, theme: PptTheme?): PptDocument.RunStyle {
        val properties = when (val xml = run.xmlObject) {
            is CTRegularTextRun -> xml.rPr
            is CTTextField -> xml.rPr
            is CTTextLineBreak -> xml.rPr
            else -> null
        }
        return PptDocument.RunStyle(
            bold = run.isBold,
            italic = run.isItalic,
            underline = run.isUnderlined,
            sizePt = run.fontSize?.toFloat(),
            // A theme colour is shown as the sRGB value it resolves to. Text with no colour
            // at all stays inherited.
            colorHex = properties?.solidFill
                ?.let { fill -> theme?.colorOf(fill) ?: fill.srgbClr?.let { PptTheme.srgbColor(it) } }
                ?.let { "#$it" },
            fontFamily = run.fontFamily,
        )
    }

    /** A paragraph's effective alignment and direction, inherited values included. */
    fun lookOf(paragraph: XSLFTextParagraph) = PptDocument.ParagraphLook(alignmentOf(paragraph), isRightToLeft(paragraph))

    /** POI has no getter for `rtl`; this is the walk its getters for the other properties make. */
    private fun isRightToLeft(paragraph: XSLFTextParagraph): Boolean =
        ParagraphPropertyFetcher<Boolean>(paragraph) { properties, found -> if (properties.isSetRtl) found.accept(properties.rtl) }
            .fetchProperty(paragraph.parentShape) ?: false

    /** A paragraph's effective alignment as its OOXML token, inherited values included. */
    private fun alignmentOf(paragraph: XSLFTextParagraph): String? = when (paragraph.textAlign) {
        TextParagraph.TextAlign.LEFT -> "l"
        TextParagraph.TextAlign.CENTER -> "ctr"
        TextParagraph.TextAlign.RIGHT -> "r"
        TextParagraph.TextAlign.JUSTIFY, TextParagraph.TextAlign.JUSTIFY_LOW,
        TextParagraph.TextAlign.DIST, TextParagraph.TextAlign.THAI_DIST -> "just"
        null -> null
    }

    /** How far PowerPoint shrinks the shape's text to fit; the sizes the editor shows are after it. */
    private fun fontScaleOf(shape: XSLFTextShape): Float {
        val fit = (shape.xmlObject as? CTShape)?.txBody?.bodyPr?.normAutofit ?: return 1f
        if (!fit.isSetFontScale) return 1f
        val scale = POIXMLUnits.parsePercent(fit.xgetFontScale()) / FULL_PERCENT.toFloat()
        return if (scale > 0f) scale else 1f
    }

    /** A line feed inside `a:t` is white space, not a new line; it is shown as a space. */
    private fun shown(text: String): String = text.replace('\n', ' ').replace('\r', ' ').replace('\u000B', ' ')

    // Writing formatting

    /** Writes what differs between [from] and [to] onto the run's properties, and nothing else. */
    private fun restyle(run: Element, from: PptDocument.RunStyle, to: PptDocument.RunStyle, fontScale: Float) {
        if (from == to) return
        val properties = child(run, "rPr") ?: create(run, "rPr").also { run.insertBefore(it, run.firstChild) }
        if (from.bold != to.bold) properties.setAttribute("b", if (to.bold) "1" else "0")
        if (from.italic != to.italic) properties.setAttribute("i", if (to.italic) "1" else "0")
        if (from.underline != to.underline) properties.setAttribute("u", if (to.underline) "sng" else "none")
        if (from.sizePt != to.sizePt) {
            val size = to.sizePt
            if (size == null) properties.removeAttribute("sz")
            else properties.setAttribute("sz", (size / fontScale * 100).roundToInt().toString())
        }
        if (from.colorHex != to.colorHex) {
            for (fill in elements(properties)) if (fill.namespaceURI == A && fill.localName in FILLS) properties.removeChild(fill)
            to.colorHex?.let { insertAfterAll(properties, solidFill(properties, it), BEFORE_FILL) }
        }
        if (from.fontFamily != to.fontFamily) {
            child(properties, "latin")?.let { properties.removeChild(it) }
            to.fontFamily?.let { family ->
                val latin = create(properties, "latin")
                latin.setAttribute("typeface", family)
                insertAfterAll(properties, latin, BEFORE_LATIN)
            }
        }
    }

    /** [hex] is six digits, or eight with alpha first, as [PptTheme] gives them. */
    private fun solidFill(near: Element, hex: String): Element {
        val digits = hex.removePrefix("#")
        val color = create(near, "srgbClr")
        color.setAttribute("val", digits.takeLast(6).uppercase())
        if (digits.length == 8) {
            val alpha = create(near, "alpha")
            alpha.setAttribute("val", (digits.take(2).toInt(16) * FULL_PERCENT.toFloat() / OPAQUE).roundToInt().toString())
            color.appendChild(alpha)
        }
        return create(near, "solidFill").also { it.appendChild(color) }
    }

    private fun insertAfterAll(parent: Element, element: Element, before: Set<String>) {
        parent.insertBefore(element, elements(parent).firstOrNull { it.namespaceURI != A || it.localName !in before })
    }

    // Elements

    private fun isDrawing(node: Node, name: String) = node.namespaceURI == A && node.localName == name

    private fun elements(parent: Node): List<Element> =
        generateSequence(parent.firstChild) { it.nextSibling }.filterIsInstance<Element>().toList()

    private fun child(parent: Node, name: String): Element? = elements(parent).firstOrNull { isDrawing(it, name) }

    /** A paragraph's children other than its properties. */
    private fun contentOf(paragraph: Element): List<Element> =
        elements(paragraph).filterNot { isDrawing(it, "pPr") || isDrawing(it, "endParaRPr") }

    private fun create(near: Node, name: String): Element = near.ownerDocument.createElementNS(A, "a:$name")

    private fun textOf(element: Element): String =
        generateSequence(element.firstChild) { it.nextSibling }.joinToString("") { it.nodeValue.orEmpty() }

    private fun setText(run: Element, text: String) {
        val element = child(run, "t") ?: create(run, "t").also { run.appendChild(it) }
        if (textOf(element) == text) return
        while (element.firstChild != null) element.removeChild(element.firstChild)
        element.appendChild(element.ownerDocument.createTextNode(text))
    }

    /** An empty paragraph with the properties of [paragraph]. */
    private fun shellOf(paragraph: Element): Element {
        val shell = create(paragraph, "p")
        for (name in listOf("pPr", "endParaRPr")) child(paragraph, name)?.let { shell.appendChild(it.cloneNode(true)) }
        return shell
    }

    /** A run like [run], or like the empty paragraph [source] says when there is none. */
    private fun newRun(near: Element, name: String, run: Run?, source: Paragraph, keepsLink: Boolean): Element {
        val element = create(near, name)
        val properties = if (run != null) run.properties else child(source.element, "endParaRPr")
        properties?.let { element.appendChild(copyAs(it, "rPr")) }
        if (!keepsLink) child(element, "rPr")?.let(::removeLinks)
        return element
    }

    private fun removeLinks(properties: Element) {
        for (link in elements(properties)) if (link.namespaceURI == A && link.localName in LINKS) properties.removeChild(link)
    }

    /** A copy of run properties under another [name]: `a:rPr` and `a:endParaRPr` are one type. */
    private fun copyAs(properties: Element, name: String): Element {
        val copy = create(properties, name)
        for (i in 0 until properties.attributes.length) {
            val attribute = properties.attributes.item(i)
            if (attribute.namespaceURI.isNullOrEmpty()) copy.setAttribute(attribute.nodeName, attribute.nodeValue)
            else copy.setAttributeNS(attribute.namespaceURI, attribute.nodeName, attribute.nodeValue)
        }
        for (child in elements(properties)) copy.appendChild(child.cloneNode(true))
        return copy
    }
}

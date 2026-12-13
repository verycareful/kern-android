package dev.kern.editors.epub

import dev.kern.shared.text.TextDifference.codePoints
import dev.kern.shared.text.TextDifference.commonTokens
import org.jsoup.Jsoup
import org.jsoup.nodes.CDataNode
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.nio.charset.Charset
import java.nio.charset.CharsetEncoder

/**
 * The text of a chapter's blocks as the editor sees it, and the way back.
 *
 * Every character shown knows where it stands in the chapter's source, so an edit replaces only
 * the characters that were typed or removed, in the source itself. Nothing is written out from a
 * parsed tree: markup, entities, white space and the XML declaration stay as the book has them.
 */
internal class EpubText private constructor(
    private val bom: String,
    private val source: String,
    private val charset: Charset,
) {

    /** A stretch of the source inside [parent]. */
    private class Piece(val from: Int, val to: Int, val parent: Element, val cdata: Boolean)

    /**
     * One character as shown. A space or a line break also has the white space after it, which
     * shows as nothing. A space that only the layout makes, between two `div`s, has no pieces.
     */
    private class Token(val key: String, val pieces: MutableList<Piece>)

    private class Place(val at: Int, val cdata: Boolean)

    /** Replaces the source from [from] to [to]. */
    private class Change(val from: Int, val to: Int, val text: String)

    private val blocks: List<Element> by lazy {
        val document = Jsoup.parse(source, "", Parser.xmlParser().setTrackPosition(true))
        (document.selectFirst("body") ?: document).select(BLOCK_SELECTOR)
    }

    /** The tag name and the text of every block, the empty ones included. */
    fun read(): List<Pair<String, String>> =
        blocks.map { block -> block.normalName() to tokensOf(block).joinToString("") { it.key } }

    /** Whether each block reads from right to left by the nearest `dir` on or around it, or null when its text decides. */
    fun directions(): List<Boolean?> = blocks.map { block ->
        generateSequence(block) { it.parent() }.map { it.attr("dir").lowercase() }.firstOrNull { it in DIRECTIONS }?.let(::directionOf)
    }

    /**
     * The chapter with the text of the blocks in [edits] replaced, or null when the result would
     * not read as it should: the edit then has no safe place in this source.
     */
    fun write(edits: Map<Int, String>): ByteArray? {
        val encoder = charset.newEncoder()
        val changes = edits.flatMap { (index, text) -> blocks.getOrNull(index)?.let { changesTo(it, text, encoder) }.orEmpty() }
        val out = StringBuilder()
        var at = 0
        // At one position, what is typed comes before what is removed.
        for (change in changes.sortedWith(compareBy({ it.from }, { it.to }))) {
            if (change.from < at) return null
            out.append(source, at, change.from).append(change.text)
            at = change.to
        }
        out.append(source, at, source.length)

        val result = EpubText(bom, out.toString(), charset)
        val expected = read().mapIndexed { index, (tag, text) -> tag to visible(edits[index] ?: text) }
        if (result.read().map { (tag, text) -> tag to visible(text) } != expected) return null
        return result.bytes()
    }

    private fun bytes(): ByteArray = (bom + source).toByteArray(charset)

    // Reading

    /** The characters of [block] that are not in a block inside it. */
    private fun tokensOf(block: Element): List<Token> {
        val tokens = ArrayList<Token>()
        var separated = false

        fun space(piece: Piece) {
            val last = tokens.lastOrNull() ?: return
            if (last.key in BLANK_KEYS) last.pieces.add(piece) else tokens.add(Token(SPACE, mutableListOf(piece)))
        }

        fun character(key: String, piece: Piece) {
            if (key.all { it in INVISIBLE }) {
                tokens.lastOrNull()?.pieces?.add(piece)
                return
            }
            if (separated && tokens.isNotEmpty() && tokens.last().key !in BLANK_KEYS) tokens.add(Token(SPACE, ArrayList()))
            separated = false
            tokens.add(Token(key, mutableListOf(piece)))
        }

        fun text(node: TextNode) {
            val range = node.sourceRange()
            if (!range.isTracked) return
            val parent = node.parent() as? Element ?: return
            val cdata = node is CDataNode
            var at = range.startPos()
            var end = range.endPos()
            if (cdata) {
                if (source.startsWith(CDATA_START, at)) at += CDATA_START.length
                if (source.startsWith(CDATA_END, end - CDATA_END.length)) end -= CDATA_END.length
            }
            while (at < end) {
                val reference = if (cdata || source[at] != '&') null else REFERENCE.matchAt(source, at)?.value
                val decoded = reference?.let { Parser.unescapeEntities(it, false) }
                val known = decoded != null && decoded != reference
                val width = if (known) reference!!.length else Character.charCount(source.codePointAt(at))
                val key = if (known) decoded!! else source.substring(at, at + width)
                val piece = Piece(at, at + width, parent, cdata)
                if (key.all { it in WHITE_SPACE }) space(piece) else character(key, piece)
                at += width
            }
        }

        fun lineBreak(element: Element) {
            val start = element.sourceRange()
            val end = element.endSourceRange()
            val to = if (element.childNodeSize() == 0 && end.isTracked) maxOf(start.endPos(), end.endPos()) else start.endPos()
            val piece = Piece(start.startPos(), to, element.parent() ?: element, cdata = false)
            // White space before a break shows as nothing.
            val before = tokens.lastOrNull()?.takeIf { it.key == SPACE }?.let { tokens.removeAt(tokens.lastIndex).pieces }
            tokens.add(Token(LINE_BREAK, (before ?: ArrayList()).apply { add(piece) }))
        }

        fun walk(node: Node) {
            when {
                node is TextNode -> text(node)
                node !is Element -> Unit
                node.normalName() in HIDDEN -> Unit
                node.`is`(BLOCK_SELECTOR) -> separated = true
                else -> {
                    val structure = node.normalName() in STRUCTURE
                    if (structure) separated = true
                    if (node.normalName() == "br") lineBreak(node)
                    node.childNodes().forEach(::walk)
                    if (structure) separated = true
                }
            }
        }

        block.childNodes().forEach(::walk)
        return tokens.dropWhile { it.key in BLANK_KEYS }.dropLastWhile { it.key in BLANK_KEYS }
    }

    // Writing

    private fun changesTo(block: Element, text: String, encoder: CharsetEncoder): List<Change> {
        val old = tokensOf(block)
        val new = typed(text)
        val keys = new.map { if (it.all { c -> c in SPACES }) SPACE else it }
        val out = ArrayList<Change>()
        var oldAt = 0
        var newAt = 0
        for ((oldKept, newKept) in alongMarkup(old, keys, commonTokens(old.map { it.key }, keys)) + (old.size to new.size)) {
            if (newAt < newKept) {
                val place = placeFor(block, old, oldAt, oldKept)
                val written = new.subList(newAt, newKept).joinToString("") { escaped(it, encoder) }
                out.add(Change(place.at, place.at, if (place.cdata) CDATA_END + written + CDATA_START else written))
            }
            for (index in oldAt until oldKept) old[index].pieces.mapTo(out) { Change(it.from, it.to, "") }
            oldAt = oldKept + 1
            newAt = newKept + 1
        }
        return out
    }

    /**
     * [kept] with each deletion or insertion moved, where the text allows it, to the edges of the
     * markup. Deleting `two ` from `<b>two</b> <i>three</i>` reads the same as deleting `wo t`,
     * which would leave the first letter of `three` bold.
     */
    private fun alongMarkup(old: List<Token>, keys: List<String>, kept: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val out = kept.toMutableList()
        fun edge(at: Int): Int {
            val before = old.getOrNull(at - 1)?.pieces?.lastOrNull()?.parent
            return if (before !== old.getOrNull(at)?.pieces?.firstOrNull()?.parent) 1 else 0
        }
        for (gap in 0..out.size) {
            val (oldEnd, newEnd) = out.getOrNull(gap) ?: (old.size to keys.size)
            val (oldStart, newStart) = out.getOrNull(gap - 1)?.let { it.first + 1 to it.second + 1 } ?: (0 to 0)
            val removed = oldEnd - oldStart
            val typed = newEnd - newStart
            if ((removed == 0) == (typed == 0)) continue

            var best = 0
            var bestEdges = edge(oldStart) + edge(oldEnd)
            var shift = 0
            while (true) {
                val moved = out.getOrNull(gap - 1 - shift) ?: break
                if (moved != (oldStart - 1 - shift to newStart - 1 - shift)) break
                if (old[oldEnd - 1 - shift].key != keys[newEnd - 1 - shift]) break
                shift++
                val edges = edge(oldStart - shift) + edge(oldEnd - shift)
                if (edges > bestEdges) {
                    best = shift
                    bestEdges = edges
                }
            }
            for (s in 0 until best) out[gap - 1 - s] = (oldEnd - 1 - s) to (newEnd - 1 - s)
        }
        return out
    }

    /**
     * Where text typed in place of [old] from [from] until [to] goes. A replacement goes where the
     * text it replaces was. Other text continues what is before it, except that text typed at
     * either end of a link or a note reference is not part of it.
     */
    private fun placeFor(block: Element, old: List<Token>, from: Int, to: Int): Place {
        for (index in from until to) old[index].pieces.firstOrNull()?.let { return Place(it.from, it.cdata) }
        val previous = old.getOrNull(from - 1)?.pieces?.lastOrNull()
        val next = old.getOrNull(to)?.pieces?.firstOrNull()
        if (previous != null) {
            val left = closedBetween(block, previous.parent, next?.parent) ?: return Place(previous.to, previous.cdata)
            return Place(maxOf(left.endSourceRange().endPos(), previous.to), cdata = false)
        }
        if (next != null) {
            val before = old.getOrNull(from - 2)?.pieces?.lastOrNull()
            val entered = closedBetween(block, next.parent, before?.parent) ?: return Place(next.from, next.cdata)
            return Place(entered.sourceRange().startPos(), cdata = false)
        }
        return Place(block.sourceRange().endPos(), cdata = false)
    }

    /** The outermost link or note reference in [block] that holds [inside] and not [outside]. */
    private fun closedBetween(block: Element, inside: Element, outside: Element?): Element? {
        fun upTo(element: Element) = generateSequence(element) { it.parent() }.takeWhile { it !== block }
        val shared = outside?.let { upTo(it).toList() }.orEmpty()
        return upTo(inside).lastOrNull { element -> element.normalName() in CLOSED && shared.none { it === element } }
    }

    /** [text] as tokens: a run of spaces is one, and what XML cannot hold is left out. */
    private fun typed(text: String): List<String> {
        val out = ArrayList<String>()
        for (point in codePoints(text.replace("\r\n", LINE_BREAK).replace("\r", LINE_BREAK))) {
            val last = out.lastOrNull()
            when {
                !allowedInXml(point.codePointAt(0)) -> Unit
                point[0] !in SPACES -> out.add(point)
                last == null || last.any { it !in SPACES } -> out.add(if (point == NO_BREAK_SPACE) point else SPACE)
                point == NO_BREAK_SPACE -> out[out.lastIndex] = last + point
            }
        }
        return out
    }

    private fun escaped(token: String, encoder: CharsetEncoder): String = when {
        token == LINE_BREAK -> "<br/>"
        token == "&" -> "&amp;"
        token == "<" -> "&lt;"
        token == ">" -> "&gt;"
        encoder.canEncode(token) -> token
        else -> codePoints(token).joinToString("") { "&#x${Integer.toHexString(it.codePointAt(0))};" }
    }

    private fun allowedInXml(point: Int): Boolean =
        point == '\t'.code || point == '\n'.code || point in 0x20..0xD7FF || point in 0xE000..0xFFFD || point in 0x10000..0x10FFFF

    /** [text] without what the layout decides: two texts that differ only there are the same edit. */
    private fun visible(text: String): String = buildString {
        for (point in codePoints(text)) {
            if (point[0] !in WHITE_SPACE && point[0] !in INVISIBLE && allowedInXml(point.codePointAt(0))) append(point)
        }
    }

    companion object {
        private val DIRECTIONS = setOf("ltr", "rtl", "auto")

        /** True for `rtl`, false for `ltr`, null for anything else. */
        fun directionOf(value: String): Boolean? = when (value.lowercase()) {
            "rtl" -> true
            "ltr" -> false
            else -> null
        }

        private const val BLOCK_SELECTOR = "h1, h2, h3, h4, h5, h6, p, li"

        private const val SPACE = " "
        private const val LINE_BREAK = "\n"
        private const val NO_BREAK_SPACE = "\u00A0"
        private val BLANK_KEYS = setOf(SPACE, LINE_BREAK)

        private const val CDATA_START = "<![CDATA["
        private const val CDATA_END = "]]>"

        private const val SPACES = " \t\u000C\u00A0"
        private const val WHITE_SPACE = "$SPACES\r\n"

        /** Soft hyphen and zero width space: in the book, not in the text to edit or search. */
        private const val INVISIBLE = "\u00AD\u200B"

        private val REFERENCE = Regex("&(?:#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);")

        private val HIDDEN = setOf("script", "style", "template")

        /** Elements that typing next to them does not extend. */
        private val CLOSED = setOf("a", "sup", "sub", "ruby")

        /** Elements that start on a line of their own, or in a cell. */
        private val STRUCTURE = setOf(
            "address", "article", "aside", "blockquote", "caption", "dd", "details", "div", "dl", "dt", "figcaption",
            "figure", "footer", "header", "hr", "main", "nav", "ol", "pre", "section", "summary", "table", "tbody", "td",
            "tfoot", "th", "thead", "tr", "ul",
        )

        private const val BOM = "\uFEFF"
        private const val DECLARATION_LENGTH = 200
        private val DECLARED_ENCODING = Regex("""^<\?xml[^>]*?\sencoding\s*=\s*["']([A-Za-z0-9._:-]+)["']""")

        fun of(bytes: ByteArray): EpubText {
            val charset = charsetOf(bytes)
            val text = String(bytes, charset)
            return EpubText(if (text.startsWith(BOM)) BOM else "", text.removePrefix(BOM), charset)
        }

        /** Whether writing the chapter's text gives back the bytes it was read from. */
        fun isLossless(bytes: ByteArray): Boolean = of(bytes).bytes().contentEquals(bytes)

        private fun charsetOf(bytes: ByteArray): Charset {
            fun startsWith(vararg start: Int) = bytes.size >= start.size && start.indices.all { bytes[it] == start[it].toByte() }
            if (startsWith(0xEF, 0xBB, 0xBF)) return Charsets.UTF_8
            if (startsWith(0xFF, 0xFE)) return Charsets.UTF_16LE
            if (startsWith(0xFE, 0xFF)) return Charsets.UTF_16BE
            val start = String(bytes, 0, minOf(bytes.size, DECLARATION_LENGTH), Charsets.ISO_8859_1)
            val name = DECLARED_ENCODING.find(start)?.groupValues?.get(1) ?: return Charsets.UTF_8
            // A declaration readable as single bytes is not UTF-16, whatever it says.
            if (name.startsWith("utf-16", ignoreCase = true)) return Charsets.UTF_8
            return runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
        }
    }
}

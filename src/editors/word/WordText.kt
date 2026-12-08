package dev.kern.editors.word

import org.w3c.dom.Element
import org.w3c.dom.Node
import kotlin.math.roundToInt

/**
 * The text of Word paragraphs as the editor sees it, and the way back.
 *
 * [read] and [write] walk the same characters: what one shows at an offset is what the other
 * changes there. A write touches only the characters that were typed, removed or restyled; every
 * other element (links, fields, pictures, references, comments, tracked changes, formatting Kern
 * does not model) stays as the file has it.
 */
internal object WordText {

    /** Stands for a footnote or endnote reference: one character, kept or deleted as a whole. */
    const val OBJECT = "￼"

    /** Elements that hold runs which are part of the paragraph's visible text. */
    private val RUN_HOLDERS = setOf("hyperlink", "fldSimple", "smartTag", "sdt", "sdtContent", "ins", "moveTo", "customXml", "dir", "bdo")

    /** Holders that typing next to them must not extend. */
    private val CLOSED_HOLDERS = setOf("hyperlink", "fldSimple")

    /** One character of the text: a letter of a `w:t`, a tab or break element, or a paragraph end. */
    private class Atom(
        val value: String,
        val paragraph: Int,
        val run: Element? = null,
        val node: Element? = null,
    )

    /** A run's place: [closer] is the node a new run must follow so as not to extend a link or field. */
    private class RunPlace(val run: Element, var closer: Node? = null, var holder: Any? = null)

    private class Piece(val style: WordDocument.RunStyle, val value: String? = null, val node: Element? = null)

    fun runsOf(paragraph: Element): List<Element> {
        val out = ArrayList<Element>()
        fun walk(parent: Element) {
            for (child in WordXml.elements(parent)) {
                when {
                    WordXml.isWord(child, "r") -> out.add(child)
                    child.localName in RUN_HOLDERS -> walk(child)
                }
            }
        }
        walk(paragraph)
        return out
    }

    fun read(run: Element): String = buildString { for (child in WordXml.elements(run)) append(valueOf(child).orEmpty()) }

    /** The text of [paragraphs], one line for each. */
    fun read(paragraphs: List<Element>): String =
        paragraphs.joinToString("\n") { paragraph -> runsOf(paragraph).joinToString("") { read(it) } }

    fun styleOf(run: Element): WordDocument.RunStyle {
        val properties = WordXml.child(run, "rPr")
        // Word draws a right to left or complex script run with the Cs forms of these three.
        val complex = WordXml.isOn(properties, "rtl") || WordXml.isOn(properties, "cs")
        fun value(name: String, attribute: String = "val") =
            properties?.let { WordXml.child(it, name) }?.let { WordXml.attribute(it, attribute) }
        val halfPoints = value(if (complex) "szCs" else "sz")?.toFloatOrNull()
        val underline = value("u")
        return WordDocument.RunStyle(
            bold = WordXml.isOn(properties, if (complex) "bCs" else "b"),
            italic = WordXml.isOn(properties, if (complex) "iCs" else "i"),
            underline = underline != null && underline != "none",
            strike = WordXml.isOn(properties, "strike"),
            sizePt = halfPoints?.takeIf { it > 0f }?.div(2f),
            colorHex = value("color")?.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }?.uppercase(),
            fontFamily = value("rFonts", "ascii") ?: value("rFonts", "hAnsi"),
            linkUrl = linkOf(run),
        )
    }

    private fun linkOf(run: Element): String? {
        val parent = run.parentNode as? Element ?: return null
        if (!WordXml.isWord(parent, "hyperlink")) return null
        return parent.getAttributeNS(WordXml.R, "id").ifEmpty { null }
    }

    private fun textOf(element: Element): String = buildString {
        var node = element.firstChild
        while (node != null) {
            append(node.nodeValue.orEmpty())
            node = node.nextSibling
        }
    }

    private fun valueOf(child: Element): String? = when {
        WordXml.isWord(child, "t") -> textOf(child)
        WordXml.isWord(child, "tab") || WordXml.isWord(child, "ptab") -> "\t"
        WordXml.isWord(child, "br") || WordXml.isWord(child, "cr") -> "\n"
        WordXml.isWord(child, "noBreakHyphen") -> "‑"
        WordXml.isWord(child, "softHyphen") -> "­"
        WordXml.isWord(child, "footnoteReference") || WordXml.isWord(child, "endnoteReference") -> OBJECT
        else -> null
    }

    /**
     * Makes [paragraphs] read as [text]. [styles] gives the style of each character of [text];
     * null leaves all formatting alone, and typed text takes that of the text it joins.
     */
    fun write(paragraphs: List<Element>, text: String, styles: List<WordDocument.RunStyle>? = null) {
        val places = paragraphs.map { placesOf(it) }
        val atoms = atomsOf(paragraphs, places)
        val tokens = codePoints(text)
        val tokenStyles = styles?.let { all ->
            var offset = 0
            tokens.map { token -> all[offset].copy(linkUrl = null).also { offset += token.length } }
        }
        val kept = commonTokens(atoms.map { it.value }, tokens)

        val styleOfRun = HashMap<Element, WordDocument.RunStyle>()
        fun base(run: Element) = styleOfRun.getOrPut(run) { styleOf(run).copy(linkUrl = null) }

        val deleted = HashSet<Int>()
        val restyled = HashMap<Int, WordDocument.RunStyle>()
        // Typed tokens, by the atom they go before or after.
        val before = HashMap<Int, MutableList<Int>>()
        val after = HashMap<Int, MutableList<Int>>()
        // Typed tokens that belong to no existing run, by paragraph.
        val loose = ArrayList<Pair<Int, List<Int>>>()
        val afterCloser = LinkedHashMap<Node, Pair<Element, MutableList<Int>>>()

        fun placeOf(atom: Atom) = places[atom.paragraph].first { it.run === atom.run }

        var oldAt = 0
        var newAt = 0
        for ((oldKept, newKept) in kept + (atoms.size to tokens.size)) {
            val removed = (oldAt until oldKept).toList()
            val typed = (newAt until newKept).toList().filter { tokens[it] != OBJECT }
            deleted.addAll(removed)
            if (typed.isNotEmpty()) {
                val replaced = removed.firstOrNull { atoms[it].run != null }
                val previous = atoms.getOrNull(oldAt - 1)?.takeIf { it.run != null }
                val next = atoms.getOrNull(oldKept)?.takeIf { it.run != null }
                when {
                    // A replacement goes where the text it replaces was, inside a link or not.
                    replaced != null -> before.getOrPut(replaced) { ArrayList() }.addAll(typed)
                    previous != null -> {
                        val place = placeOf(previous)
                        val leaving = place.holder != null && (next == null || placeOf(next).holder !== place.holder)
                        when {
                            !leaving -> after.getOrPut(oldAt - 1) { ArrayList() }.addAll(typed)
                            next != null && placeOf(next).holder == null -> before.getOrPut(oldKept) { ArrayList() }.addAll(typed)
                            else -> afterCloser.getOrPut(place.closer!!) { place.run to ArrayList() }.second.addAll(typed)
                        }
                    }
                    next != null -> before.getOrPut(oldKept) { ArrayList() }.addAll(typed)
                    else -> loose.add((atoms.getOrNull(oldAt)?.paragraph ?: paragraphs.lastIndex) to typed)
                }
            }
            if (oldKept < atoms.size && tokenStyles != null) {
                val run = atoms[oldKept].run
                if (run != null && tokenStyles[newKept] != base(run)) restyled[oldKept] = tokenStyles[newKept]
            }
            oldAt = oldKept + 1
            newAt = newKept + 1
        }

        fun typedPieces(indices: List<Int>, fallback: WordDocument.RunStyle) =
            indices.map { Piece(tokenStyles?.get(it) ?: fallback, value = tokens[it]) }

        val touched = (deleted + restyled.keys + before.keys + after.keys).mapNotNull { atoms[it].run }.toSet()
        val atomIndices = atoms.indices.filter { atoms[it].run != null }.groupBy { atoms[it].run!! }
        for (run in touched) {
            val style = base(run)
            val pieces = ArrayList<Piece>()
            val byNode = atomIndices.getValue(run).groupBy { atoms[it].node!! }
            for (child in WordXml.elements(run)) {
                if (WordXml.isWord(child, "rPr")) continue
                val indices = byNode[child]
                if (indices == null) {
                    pieces.add(Piece(pieces.lastOrNull()?.style ?: style, node = child))
                    continue
                }
                for (index in indices) {
                    before[index]?.let { pieces.addAll(typedPieces(it, style)) }
                    if (index !in deleted) {
                        val isText = WordXml.isWord(child, "t")
                        pieces.add(
                            Piece(
                                restyled[index] ?: style,
                                value = atoms[index].value.takeIf { isText },
                                node = child.takeIf { !isText },
                            ),
                        )
                    }
                    after[index]?.let { pieces.addAll(typedPieces(it, style)) }
                }
            }
            rebuild(run, style, pieces)
        }

        for ((closer, entry) in afterCloser) {
            val (source, indices) = entry
            val run = emptyRun(source)
            WordXml.insertAfter(run, closer)
            rebuild(run, base(source), typedPieces(indices, base(source)))
        }
        for ((paragraph, indices) in loose) {
            val target = paragraphs[paragraph]
            val run = places[paragraph].lastOrNull { it.holder == null }?.run
                ?: WordXml.create(target, "r").also { target.appendChild(it) }
            val style = base(run)
            val existing = WordXml.elements(run).filterNot { WordXml.isWord(it, "rPr") }.map { Piece(style, node = it) }
            rebuild(run, style, existing + typedPieces(indices, style))
        }

        // A removed paragraph end joins the next paragraph onto this one.
        for (index in deleted.sortedDescending()) {
            val atom = atoms[index]
            if (atom.run != null) continue
            val first = paragraphs[atom.paragraph]
            val second = paragraphs[atom.paragraph + 1]
            for (child in WordXml.elements(second)) if (!WordXml.isWord(child, "pPr")) first.appendChild(child)
            WordXml.remove(second)
        }
    }

    private fun atomsOf(paragraphs: List<Element>, places: List<List<RunPlace>>): List<Atom> {
        val atoms = ArrayList<Atom>()
        paragraphs.indices.forEach { p ->
            if (p > 0) atoms.add(Atom("\n", p - 1))
            for (place in places[p]) {
                for (child in WordXml.elements(place.run)) {
                    val value = valueOf(child) ?: continue
                    for (token in codePoints(value)) atoms.add(Atom(token, p, place.run, child))
                }
            }
        }
        return atoms
    }

    /** The runs of a paragraph, each marked with the link or field it sits in, if any. */
    private fun placesOf(paragraph: Element): List<RunPlace> {
        val places = runsOf(paragraph).map { RunPlace(it) }
        for (place in places) {
            var node = place.run.parentNode
            while (node != null && node !== paragraph) {
                if (node.localName in CLOSED_HOLDERS) {
                    place.holder = node
                    place.closer = node
                }
                node = node.parentNode
            }
        }
        // A complex field spans sibling runs, from its begin mark to its end mark.
        var depth = 0
        var field = ArrayList<RunPlace>()
        for (place in places) {
            val marks = WordXml.children(place.run, "fldChar").map { WordXml.attribute(it, "fldCharType") }
            val inside = depth > 0 || "begin" in marks
            depth += marks.count { it == "begin" } - marks.count { it == "end" }
            if (!inside) continue
            field.add(place)
            if (depth <= 0) {
                val key = Any()
                for (member in field) {
                    member.holder = key
                    member.closer = place.run
                }
                field = ArrayList()
                depth = 0
            }
        }
        return places
    }

    private fun emptyRun(source: Element): Element {
        val run = source.cloneNode(false) as Element
        WordXml.child(source, "rPr")?.let { run.appendChild(it.cloneNode(true)) }
        return run
    }

    /** Puts [pieces] back into [run], splitting it wherever the style changes. */
    private fun rebuild(run: Element, base: WordDocument.RunStyle, pieces: List<Piece>) {
        val blank = emptyRun(run)
        for (child in WordXml.elements(run)) if (!WordXml.isWord(child, "rPr")) run.removeChild(child)
        var target = run
        var current: WordDocument.RunStyle? = null
        val text = StringBuilder()
        fun flush() {
            if (text.isEmpty()) return
            val element = WordXml.create(target, "t")
            element.setAttributeNS("http://www.w3.org/XML/1998/namespace", "xml:space", "preserve")
            element.appendChild(element.ownerDocument.createTextNode(text.toString()))
            target.appendChild(element)
            text.setLength(0)
        }
        for (piece in pieces) {
            if (piece.style != current) {
                flush()
                if (current != null) {
                    val next = blank.cloneNode(true) as Element
                    WordXml.insertAfter(next, target)
                    target = next
                }
                current = piece.style
                apply(target, base, piece.style)
            }
            when {
                piece.node != null -> {
                    flush()
                    target.appendChild(piece.node)
                }
                piece.value == "\n" || piece.value == "\t" -> {
                    flush()
                    target.appendChild(WordXml.create(target, if (piece.value == "\n") "br" else "tab"))
                }
                else -> text.append(piece.value)
            }
        }
        flush()
    }

    /** Writes what differs between [from] and [to] onto the run's properties, and nothing else. */
    private fun apply(run: Element, from: WordDocument.RunStyle, to: WordDocument.RunStyle) {
        if (from == to) return
        val properties = WordXml.runProperties(run)
        if (from.bold != to.bold) {
            WordXml.setOn(properties, "b", to.bold)
            WordXml.setOn(properties, "bCs", to.bold)
        }
        if (from.italic != to.italic) {
            WordXml.setOn(properties, "i", to.italic)
            WordXml.setOn(properties, "iCs", to.italic)
        }
        if (from.strike != to.strike) WordXml.setOn(properties, "strike", to.strike)
        if (from.underline != to.underline) {
            WordXml.setAttribute(WordXml.property(properties, "u"), "val", if (to.underline) "single" else "none")
        }
        if (from.sizePt != to.sizePt) {
            for (name in listOf("sz", "szCs")) {
                val size = to.sizePt
                if (size == null) {
                    WordXml.removeProperty(properties, name)
                } else {
                    WordXml.setAttribute(WordXml.property(properties, name), "val", (size * 2).roundToInt().toString())
                }
            }
        }
        if (from.colorHex != to.colorHex) {
            WordXml.removeProperty(properties, "color")
            to.colorHex?.let { WordXml.setAttribute(WordXml.property(properties, "color"), "val", it) }
        }
        if (from.fontFamily != to.fontFamily) {
            val fonts = WordXml.property(properties, "rFonts")
            for (slot in listOf("ascii", "hAnsi", "cs")) {
                val family = to.fontFamily
                if (family == null) WordXml.removeAttribute(fonts, slot) else WordXml.setAttribute(fonts, slot, family)
            }
        }
    }

    private fun codePoints(text: String): List<String> {
        val out = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val width = Character.charCount(text.codePointAt(i))
            out.add(text.substring(i, i + width))
            i += width
        }
        return out
    }

    /** A longest common subsequence of [old] and [new], as pairs of positions in order. */
    private fun commonTokens(old: List<String>, new: List<String>): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()

        // Lengths of the common subsequences of old[a until b] with each prefix of new[c until d],
        // or with each suffix when reading backwards. Two rows keep the memory linear.
        fun lengths(a: Int, b: Int, c: Int, d: Int, backwards: Boolean): IntArray {
            var previous = IntArray(d - c + 1)
            var row = IntArray(d - c + 1)
            for (i in 0 until b - a) {
                val token = old[if (backwards) b - 1 - i else a + i]
                for (j in 1..d - c) {
                    row[j] = if (token == new[if (backwards) d - j else c + j - 1]) {
                        previous[j - 1] + 1
                    } else {
                        maxOf(previous[j], row[j - 1])
                    }
                }
                previous = row.also { row = previous }
            }
            return previous
        }

        fun solve(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
            var a = oldStart
            var b = oldEnd
            var c = newStart
            var d = newEnd
            while (a < b && c < d && old[a] == new[c]) out.add(a++ to c++)
            val tail = ArrayList<Pair<Int, Int>>()
            while (a < b && c < d && old[b - 1] == new[d - 1]) tail.add(--b to --d)
            if (b - a == 1) {
                (c until d).firstOrNull { new[it] == old[a] }?.let { out.add(a to it) }
            } else if (b - a > 1 && d > c) {
                val middle = (a + b) / 2
                val head = lengths(a, middle, c, d, backwards = false)
                val rest = lengths(middle, b, c, d, backwards = true)
                val split = (0..d - c).maxBy { head[it] + rest[d - c - it] }
                solve(a, middle, c, c + split)
                solve(middle, b, c + split, d)
            }
            out.addAll(tail.asReversed())
        }

        solve(0, old.size, 0, new.size)
        return out
    }
}

package dev.kern.editors.word

import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Reading and writing a `w:tbl`. Rows and cells move with everything they hold, a cell is
 * rewritten only when its text changed, and an added row or cell takes the formatting and text
 * direction of its neighbour. Rows and cells inside content controls are read and edited in place,
 * and what the controls protect stays as it is (see [WordControls]).
 */
internal object WordTables {

    private const val W14 = "http://schemas.microsoft.com/office/word/2010/wordml"

    private val TRACKED = listOf(
        "ins", "del", "moveFrom", "moveTo", "cellIns", "cellDel", "cellMerge",
        "trPrChange", "tcPrChange", "pPrChange", "rPrChange",
    )

    fun read(table: Element, direction: WordDirection): WordDocument.TableBlock {
        val rowElements = rowsOf(table)
        val rows = rowElements.map { cellsOf(it) }
        val readOnly = HashSet<WordDocument.CellRef>()
        val cellsOfControl = LinkedHashMap<Element, MutableSet<WordDocument.CellRef>>()
        val rowsOfControl = HashMap<Element, MutableSet<Int>>()
        rows.forEachIndexed { r, row ->
            for (control in WordControls.around(rowElements[r], table)) rowsOfControl.getOrPut(control) { HashSet() }.add(r)
            row.forEachIndexed { c, cell ->
                val ref = WordDocument.CellRef(r, c)
                val around = WordControls.around(cell, table)
                for (control in around + WordControls.inside(cell, nestedTables = true)) {
                    cellsOfControl.getOrPut(control) { HashSet() }.add(ref)
                }
                if ((around + WordControls.inside(cell, nestedTables = false)).any(WordControls::isReadOnly)) readOnly.add(ref)
            }
        }
        val columns = gridOf(table).size
        fun any(name: String) = rows.any { row -> row.any { has(it, "tcPr", name) } }
        val verticalMerge = any("vMerge")
        val offset = rowElements.any { has(it, "trPr", "gridBefore") || has(it, "trPr", "gridAfter") }
        return WordDocument.TableBlock(
            rows = rows.map { row -> row.map { WordText.read(paragraphsOf(it)) } },
            rowsLocked = verticalMerge,
            columnsLocked = verticalMerge || offset || any("gridSpan") || any("hMerge") ||
                rows.any { it.size != rows.first().size || (columns > 0 && it.size != columns) },
            rightToLeft = direction.isTableRightToLeft(table),
            cellsRightToLeft = rows.map { row ->
                row.map { cell -> paragraphsOf(cell).firstOrNull()?.let { direction.isParagraphRightToLeft(it, table) } ?: false }
            },
            cellSpans = rows.map { row -> row.map { valueOf(it, "tcPr", "gridSpan") ?: 1 } },
            columnsBeforeRows = rowElements.map { valueOf(it, "trPr", "gridBefore") ?: 0 },
            readOnlyCells = readOnly,
            controls = cellsOfControl.filterKeys { WordControls.keepsContent(it) || WordControls.keepsItself(it) }
                .map { (control, cells) ->
                    WordDocument.TableControl(
                        cells = cells,
                        rows = rowsOfControl[control].orEmpty(),
                        keepsContent = WordControls.keepsContent(control),
                        keepsItself = WordControls.keepsItself(control),
                        repeats = WordControls.isRepeatingSection(control) || WordControls.isRepeatingItem(control),
                    )
                },
            rowsBound = rowsOfControl.keys.any { WordControls.isRepeatingSection(it) && WordControls.isBound(it) },
            gridWidths = gridOf(table).map { WordXml.attribute(it, "w")?.toIntOrNull() ?: 0 },
        )
    }

    fun write(table: Element, edit: WordDocument.TableEdit, direction: WordDirection, placeholderStyles: Set<String>) {
        val current = read(table, direction)
        val rows = rowsOf(table)
        val rowsChanged = edit.rowSources != rows.indices.toList()
        val columnsChanged = edit.rowSources.indices.any { r ->
            val source = edit.rowSources[r] ?: return@any false
            edit.cellSources[r] != current.rows[source].indices.toList()
        }
        check(!(rowsChanged && current.rowsLocked)) { "Rows of a merged table cannot change" }
        check(!(columnsChanged && current.columnsLocked)) { "Columns of a merged table cannot change" }
        check(current.allows(edit)) { "A content control protects this part of the table" }

        // New rows and cells are copied before anything moves, while their neighbours are whole.
        val targets = edit.rowSources.mapIndexed { r, source ->
            if (source != null) {
                rows[source]
            } else {
                val neighbour = neighbourOf(edit.rowSources, r)?.let { rows[it] } ?: rows.last()
                blankRow(neighbour, edit.rows[r].size, placeholderStyles)
            }
        }
        val cells = targets.mapIndexed { r, row ->
            val own = cellsOf(row)
            if (edit.rowSources[r] == null) {
                own
            } else {
                edit.cellSources[r].mapIndexed { c, source ->
                    if (source != null) own[source]
                    else blankCell(own[neighbourOf(edit.cellSources[r], c) ?: own.lastIndex], placeholderStyles)
                }
            }
        }

        if (columnsChanged) writeGrid(table, edit)
        targets.forEachIndexed { r, row ->
            replace(row, "tc", cellsOf(row), cells[r])
            cells[r].forEachIndexed { c, cell ->
                val paragraphs = paragraphsOf(cell)
                val text = edit.rows[r][c]
                if (WordText.read(paragraphs) != text) {
                    WordControls.retype(cell, table, placeholderStyles) {
                        // A cell may hold no paragraph to write into: only a nested table, or an empty control.
                        WordText.write(paragraphs.ifEmpty { listOf(WordXml.create(cell, "p").also { cell.appendChild(it) }) }, text)
                    }
                }
            }
        }
        replace(table, "tr", rows, targets)
    }

    private fun rowsOf(table: Element) = WordControls.within(table, "tr")

    private fun cellsOf(row: Element) = WordControls.within(row, "tc")

    private fun paragraphsOf(cell: Element) = WordControls.within(cell, "p")

    private fun gridOf(table: Element) = WordXml.child(table, "tblGrid")?.let { WordXml.children(it, "gridCol") }.orEmpty()

    private fun has(element: Element, properties: String, name: String) =
        WordXml.child(element, properties)?.let { WordXml.child(it, name) } != null

    private fun valueOf(element: Element, properties: String, name: String) =
        WordXml.child(element, properties)?.let { WordXml.child(it, name) }?.let { WordXml.attribute(it, "val") }?.toIntOrNull()

    /** The row and cell of the file whose formatting the cell at [row], [col] of [edit] has or is given by [write]. */
    fun formatSourceOf(edit: WordDocument.TableEdit, row: Int, col: Int): Pair<Int, Int>? {
        val own = edit.rowSources[row]
        if (own == null) return neighbourOf(edit.rowSources, row)?.let { it to col }
        val cells = edit.cellSources[row]
        return (cells[col] ?: neighbourOf(cells, col))?.let { own to it }
    }

    /** The source of the nearest entry before [at] that has one, else of the nearest after it. */
    fun neighbourOf(sources: List<Int?>, at: Int): Int? =
        (at - 1 downTo 0).firstNotNullOfOrNull { sources[it] } ?: (at + 1 until sources.size).firstNotNullOfOrNull { sources[it] }

    /**
     * Turns the [present] [name] elements of [container], which content controls may wrap, into
     * [wanted]. Kept elements do not move, so whatever stands around and between them stays. A new
     * one goes after the one before it: inside a control only when the control also holds the kept
     * one after it, or as a new item of a repeating section. A control left with nothing goes.
     */
    private fun replace(container: Element, name: String, present: List<Element>, wanted: List<Element>) {
        if (present == wanted) return
        val end: Node? = present.lastOrNull()?.nextSibling
        var previous: Element? = null
        wanted.forEachIndexed { i, element ->
            if (element !in present) {
                val next = wanted.drop(i + 1).firstOrNull { it in present }
                val item = WordControls.itemToRepeat(previous, next, container)
                val before = previous
                if (item != null) {
                    val copy = WordControls.itemHolding(item, element)
                    if (before != null) WordXml.insertAfter(copy, item) else item.parentNode.insertBefore(copy, item)
                } else if (before != null) {
                    WordXml.insertAfter(element, childHolding(sharedLevel(before, next, container), before))
                } else {
                    container.insertBefore(element, present.firstOrNull()?.let { childHolding(container, it) } ?: end)
                }
            }
            previous = element
        }
        for (element in present) if (element !in wanted) WordControls.removeWithEmptied(element, container, name)
    }

    /** The closest node below or at [container] that holds both [first] and [second]. */
    private fun sharedLevel(first: Element, second: Element?, container: Element): Node {
        if (second == null) return container
        fun ancestors(node: Node) = generateSequence(node.parentNode) { it.parentNode }
        val ofFirst = ancestors(first).takeWhile { it != container }.toList()
        return ancestors(second).firstOrNull { it == container || it in ofFirst } ?: container
    }

    /** The child of [level] that is, or holds, [element]. */
    private fun childHolding(level: Node, element: Node): Node {
        var node = element
        while (node.parentNode != level) node = node.parentNode
        return node
    }

    private fun writeGrid(table: Element, edit: WordDocument.TableEdit) {
        val grid = WordXml.child(table, "tblGrid") ?: return
        val columns = gridOf(table)
        if (columns.isEmpty()) return
        val sources = edit.rowSources.indices.firstOrNull { edit.rowSources[it] != null }?.let { edit.cellSources[it] } ?: return
        val wanted = sources.mapIndexed { c, source ->
            if (source != null) columns[source]
            else columns[neighbourOf(sources, c) ?: columns.lastIndex].cloneNode(true) as Element
        }
        replace(grid, "gridCol", columns, wanted)
    }

    private fun blankRow(neighbour: Element, width: Int, placeholderStyles: Set<String>): Element {
        val row = neighbour.cloneNode(true) as Element
        row.removeAttributeNS(W14, "paraId")
        // A copy of a heading row is an ordinary row.
        WordXml.child(row, "trPr")?.let { properties -> WordXml.child(properties, "tblHeader")?.let(WordXml::remove) }
        row.removeAttributeNS(W14, "textId")
        WordXml.child(row, "trPr")?.let { removeAll(it, TRACKED) }
        val own = cellsOf(row)
        val cells = List(width) { blankCell(own[it.coerceAtMost(own.lastIndex)], placeholderStyles) }
        // Only the row's properties are copied: a control or a range marker carries an id of its own.
        for (child in WordXml.elements(row)) {
            if (!WordXml.isWord(child, "trPr") && !WordXml.isWord(child, "tblPrEx")) row.removeChild(child)
        }
        cells.forEach(row::appendChild)
        return row
    }

    /** Removes every element under [element] that has one of [names]. */
    private fun removeAll(element: Element, names: List<String>) {
        for (child in WordXml.elements(element)) {
            if (names.any { WordXml.isWord(child, it) }) element.removeChild(child) else removeAll(child, names)
        }
    }

    /** A copy of [neighbour] with its cell, paragraph and character formatting and no content. */
    private fun blankCell(neighbour: Element, placeholderStyles: Set<String>): Element {
        val cell = neighbour.cloneNode(true) as Element
        val template = paragraphsOf(neighbour).firstOrNull()?.let { WordText.runsOf(it).firstOrNull() }
        // The first paragraph comes out of any control around it; the copy is a plain cell.
        val first = paragraphsOf(cell).firstOrNull()?.also { cell.appendChild(it) }
        for (child in WordXml.elements(cell)) {
            if (!WordXml.isWord(child, "tcPr") && child !== first) cell.removeChild(child)
        }
        val paragraph = first ?: WordXml.create(cell, "p").also { cell.appendChild(it) }
        paragraph.removeAttributeNS(W14, "paraId")
        paragraph.removeAttributeNS(W14, "textId")
        for (child in WordXml.elements(paragraph)) if (!WordXml.isWord(child, "pPr")) paragraph.removeChild(child)
        template?.let { WordXml.child(it, "rPr") }?.let { properties ->
            val run = WordXml.create(paragraph, "r")
            run.appendChild(properties.cloneNode(true))
            paragraph.appendChild(run)
        }
        // A copy takes the formatting, not the record of who changed the original.
        removeAll(cell, TRACKED)
        WordControls.removePlaceholderStyle(cell, placeholderStyles)
        return cell
    }
}

package dev.kern.editors.word

import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Reading and writing a `w:tbl`. Rows and cells move with everything they hold, a cell is
 * rewritten only when its text changed, and an added row or cell takes the formatting and text
 * direction of its neighbour.
 */
internal object WordTables {

    private const val W14 = "http://schemas.microsoft.com/office/word/2010/wordml"

    private val TRACKED = listOf(
        "ins", "del", "moveFrom", "moveTo", "cellIns", "cellDel", "cellMerge",
        "trPrChange", "tcPrChange", "pPrChange", "rPrChange",
    )

    /** The elements that open or close a range by id, which a copy would give to a second range. */
    private val RANGE_MARKERS = listOf(
        "bookmarkStart", "bookmarkEnd", "commentRangeStart", "commentRangeEnd", "permStart", "permEnd",
        "moveFromRangeStart", "moveFromRangeEnd", "moveToRangeStart", "moveToRangeEnd",
        "customXmlInsRangeStart", "customXmlInsRangeEnd", "customXmlDelRangeStart", "customXmlDelRangeEnd",
        "customXmlMoveFromRangeStart", "customXmlMoveFromRangeEnd", "customXmlMoveToRangeStart", "customXmlMoveToRangeEnd",
    )

    fun read(table: Element, direction: WordDirection): WordDocument.TableBlock {
        val rows = rowsOf(table).map { cellsOf(it) }
        val columns = gridOf(table).size
        fun any(name: String) = rows.any { row -> row.any { has(it, "tcPr", name) } }
        val verticalMerge = any("vMerge")
        val offset = rowsOf(table).any { has(it, "trPr", "gridBefore") || has(it, "trPr", "gridAfter") }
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
            columnsBeforeRows = rowsOf(table).map { valueOf(it, "trPr", "gridBefore") ?: 0 },
        )
    }

    fun write(table: Element, edit: WordDocument.TableEdit, direction: WordDirection) {
        val current = read(table, direction)
        val rows = rowsOf(table)
        val rowsChanged = edit.rowSources != rows.indices.toList()
        val columnsChanged = edit.rowSources.indices.any { r ->
            val source = edit.rowSources[r] ?: return@any false
            edit.cellSources[r] != current.rows[source].indices.toList()
        }
        check(!(rowsChanged && current.rowsLocked)) { "Rows of a merged table cannot change" }
        check(!(columnsChanged && current.columnsLocked)) { "Columns of a merged table cannot change" }

        // New rows and cells are copied before anything moves, while their neighbours are whole.
        val targets = edit.rowSources.mapIndexed { r, source ->
            if (source != null) {
                rows[source]
            } else {
                val neighbour = neighbourOf(edit.rowSources, r)?.let { rows[it] } ?: rows.last()
                blankRow(neighbour, edit.rows[r].size)
            }
        }
        val cells = targets.mapIndexed { r, row ->
            val own = cellsOf(row)
            if (edit.rowSources[r] == null) {
                own
            } else {
                edit.cellSources[r].mapIndexed { c, source ->
                    if (source != null) own[source]
                    else blankCell(own[neighbourOf(edit.cellSources[r], c) ?: own.lastIndex])
                }
            }
        }

        if (columnsChanged) writeGrid(table, edit)
        targets.forEachIndexed { r, row ->
            replace(row, cellsOf(row), cells[r])
            cells[r].forEachIndexed { c, cell ->
                val paragraphs = paragraphsOf(cell)
                val text = edit.rows[r][c]
                if (WordText.read(paragraphs) != text) {
                    // A cell whose paragraphs all sit in a content control has none to write into.
                    WordText.write(paragraphs.ifEmpty { listOf(WordXml.create(cell, "p").also { cell.appendChild(it) }) }, text)
                }
            }
        }
        replace(table, rows, targets)
    }

    private fun rowsOf(table: Element) = WordXml.children(table, "tr")

    private fun cellsOf(row: Element) = WordXml.children(row, "tc")

    private fun paragraphsOf(cell: Element) = WordXml.children(cell, "p")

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
    private fun neighbourOf(sources: List<Int?>, at: Int): Int? =
        (at - 1 downTo 0).firstNotNullOfOrNull { sources[it] } ?: (at + 1 until sources.size).firstNotNullOfOrNull { sources[it] }

    /**
     * Turns the [present] children of [parent] into [wanted]. Kept elements do not move, so whatever
     * stands between them (bookmarks, content controls) stays where it is; a new one goes after the
     * one before it.
     */
    private fun replace(parent: Element, present: List<Element>, wanted: List<Element>) {
        if (present == wanted) return
        val end: Node? = present.lastOrNull()?.nextSibling
        var previous: Element? = null
        for (element in wanted) {
            if (element !in present) {
                val before = previous
                if (before != null) WordXml.insertAfter(element, before)
                else parent.insertBefore(element, present.firstOrNull() ?: end)
            }
            previous = element
        }
        for (element in present) if (element !in wanted) parent.removeChild(element)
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
        replace(grid, columns, wanted)
    }

    private fun blankRow(neighbour: Element, width: Int): Element {
        val row = neighbour.cloneNode(true) as Element
        row.removeAttributeNS(W14, "paraId")
        // A copy of a heading row is an ordinary row.
        WordXml.child(row, "trPr")?.let { properties -> WordXml.child(properties, "tblHeader")?.let(WordXml::remove) }
        row.removeAttributeNS(W14, "textId")
        WordXml.child(row, "trPr")?.let { removeAll(it, TRACKED) }
        removeAll(row, RANGE_MARKERS)
        val own = cellsOf(row)
        replace(row, own, List(width) { blankCell(own[it.coerceAtMost(own.lastIndex)]) })
        return row
    }

    /** Removes every element under [element] that has one of [names]. */
    private fun removeAll(element: Element, names: List<String>) {
        for (child in WordXml.elements(element)) {
            if (names.any { WordXml.isWord(child, it) }) element.removeChild(child) else removeAll(child, names)
        }
    }

    /** A copy of [neighbour] with its cell, paragraph and character formatting and no content. */
    private fun blankCell(neighbour: Element): Element {
        val cell = neighbour.cloneNode(true) as Element
        val template = paragraphsOf(neighbour).firstOrNull()?.let { WordText.runsOf(it).firstOrNull() }
        val first = paragraphsOf(cell).firstOrNull()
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
        return cell
    }
}

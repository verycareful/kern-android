package dev.kern.editors.word

import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.IBodyElement
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFTable
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger

/**
 * Apache POI bridge for .docx documents (XWPF) with full rich-text, formatting,
 * table editing, and structural block support.
 *
 * Reads the body in element order (paragraphs interleaved with tables and media)
 * so block indices remain stable across all editing operations.
 *
 * Saving changes only what was edited: the characters and character styles that differ (see
 * [WordText]), the paragraph properties that were set, and the rows, columns and cells of a
 * table that changed (see [WordTables]). Everything else stays as the file has it.
 */
object WordDocument {

    /** Twips in one of each unit a WordprocessingML universal measure may carry (1440 twips to the inch). */
    private val TWIPS_PER_UNIT = mapOf(
        "in" to 1440.0,
        "cm" to 1440.0 / 2.54,
        "mm" to 144.0 / 2.54,
        "pt" to 20.0,
        "pc" to 240.0,
        "pi" to 240.0,
    )

    /** Paragraph styles, mapped to standard display metrics. */
    enum class Kind { TITLE, HEADING1, HEADING2, BODY }

    /** Text alignment options. */
    enum class Align { START, CENTER, END, JUSTIFY }

    /** List formatting options. */
    enum class ListType { NONE, BULLET, NUMBER }

    /**
     * Character-level formatting for a run. Null fields inherit the paragraph / style default.
     * A run's fonts are not part of it: a save leaves them as the file has them.
     */
    data class RunStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val sizePt: Float? = null,
        val colorHex: String? = null,
        val linkUrl: String? = null,
    )

    /** A styled text run. */
    data class Run(val text: String, val style: RunStyle = RunStyle())

    /** Paragraph-level formatting properties. */
    data class ParaProps(
        val kind: Kind = Kind.BODY,
        val styleId: String? = null,
        val align: Align = Align.START,
        val listType: ListType = ListType.NONE,
        val indentTwips: Int = 0,
        /** The paragraph reads from right to left; its leading side, where [Align.START] is, is the right one. */
        val rightToLeft: Boolean = false,
    ) {
        /** The alignment that puts the text on the left of the page, and the one that puts it on the right. */
        val leftAlign: Align get() = if (rightToLeft) Align.END else Align.START
        val rightAlign: Align get() = if (rightToLeft) Align.START else Align.END
    }

    /** Patch updates for paragraph properties. */
    data class ParaPropsUpdate(
        val kind: Kind? = null,
        val align: Align? = null,
        val listType: ListType? = null,
        val indentTwips: Int? = null,
    )

    /** Document block interface. */
    sealed interface Block

    /** An editable or rendered body paragraph. */
    data class ParagraphBlock(
        val props: ParaProps,
        val runs: List<Run>,
        val editable: Boolean = true,
    ) : Block {
        val text: String get() = runs.joinToString("") { it.text }
    }

    /**
     * An editable table represented as a 2D grid of cell strings; the paragraphs of a cell are
     * separated by newlines. A vertical merge ties rows together and any merge ties columns, so
     * the structure marked locked cannot change.
     */
    data class TableBlock(
        val rows: List<List<String>>,
        val rowsLocked: Boolean = false,
        val columnsLocked: Boolean = false,
        /** The first column is the rightmost one. */
        val rightToLeft: Boolean = false,
        /** Whether the text of each cell in the file reads from right to left. */
        val cellsRightToLeft: List<List<Boolean>> = emptyList(),
        /** The grid columns each cell of the file covers. */
        val cellSpans: List<List<Int>> = emptyList(),
        /** The grid columns each row of the file leaves empty before its first cell. */
        val columnsBeforeRows: List<Int> = emptyList(),
        /** The cells of the file whose text a content control protects. */
        val readOnlyCells: Set<CellRef> = emptySet(),
        /** The content controls that limit what may be added or removed. */
        val controls: List<TableControl> = emptyList(),
        /** A repeating section is filled from a data part of the file, so the rows cannot change. */
        val rowsBound: Boolean = false,
        /** The widths the file gives its grid columns, 0 for one it gives none. */
        val gridWidths: List<Int> = emptyList(),
    ) : Block {
        /**
         * The width of each grid column of [edit], this table as edited, in the file's own units,
         * or 0 where the file gives none. An added column is as wide as its neighbour.
         */
        fun columnWeights(edit: TableEdit): List<Int> {
            val count = columnCount(edit)
            val row = edit.rowSources.indexOfFirst { it != null }
            // Where the columns cannot change they are the grid's own. Otherwise every cell is one column.
            if (columnsLocked || row < 0) return List(count) { gridWidths.getOrElse(it) { 0 } }
            val cells = edit.cellSources[row]
            return List(count) { column ->
                val source = cells.getOrNull(column) ?: WordTables.neighbourOf(cells, column)
                source?.let(gridWidths::getOrNull) ?: 0
            }
        }

        /** Whether a content control protects the text of a cell of [edit]; an added cell has none. */
        fun isReadOnly(edit: TableEdit, row: Int, col: Int): Boolean {
            val source = edit.rowSources.getOrNull(row) ?: return false
            val cell = edit.cellSources[row].getOrNull(col) ?: return false
            return CellRef(source, cell) in readOnlyCells
        }

        /** Whether [edit] leaves alone everything the table's content controls protect. */
        fun allows(edit: TableEdit): Boolean {
            if (rowsBound && edit.rowSources != rows.indices.toList()) return false
            val kept = HashSet<CellRef>()
            edit.rowSources.forEachIndexed { r, source ->
                if (source == null) return@forEachIndexed
                edit.cellSources[r].forEachIndexed { c, cell ->
                    if (cell == null) return@forEachIndexed
                    val ref = CellRef(source, cell)
                    if (ref in readOnlyCells && edit.rows[r][c] != rows[source][cell]) return false
                    kept.add(ref)
                }
            }
            val addedRows = gapsOf(edit.rowSources)
            val addedCells = edit.rowSources.indices.flatMap { r ->
                val row = edit.rowSources[r] ?: return@flatMap emptyList()
                gapsOf(edit.cellSources[r]).map { (before, after) ->
                    AddedCell(row, before?.let { CellRef(row, it) }, after?.let { CellRef(row, it) })
                }
            }
            return controls.all { it.allowsRemovals(kept) && it.allowsAdditions(addedRows, addedCells) }
        }

        /** For each entry the user added, the sources of the nearest ones of the file before and after it. */
        private fun gapsOf(sources: List<Int?>): List<Pair<Int?, Int?>> = sources.indices.filter { sources[it] == null }.map { at ->
            sources.subList(0, at).lastOrNull { it != null } to sources.subList(at + 1, sources.size).firstOrNull { it != null }
        }

        fun canInsertRow(edit: TableEdit, at: Int): Boolean = !rowsLocked && allows(edit.insertRow(at))

        fun canDeleteRow(edit: TableEdit, at: Int): Boolean = !rowsLocked && allows(edit.deleteRow(at))

        fun canInsertColumn(edit: TableEdit, at: Int): Boolean = !columnsLocked && allows(edit.insertColumn(at))

        fun canDeleteColumn(edit: TableEdit, at: Int): Boolean = !columnsLocked && allows(edit.deleteColumn(at))

        /** The grid columns the cell of [edit], this table as edited, covers. */
        fun spanOf(edit: TableEdit, row: Int, col: Int): Int {
            val (sourceRow, sourceCell) = WordTables.formatSourceOf(edit, row, col) ?: return 1
            return cellSpans.getOrNull(sourceRow)?.getOrNull(sourceCell) ?: 1
        }

        /** The grid columns of [edit] left empty before the first cell of [row]. */
        fun columnsBefore(edit: TableEdit, row: Int): Int {
            val source = WordTables.formatSourceOf(edit, row, 0)?.first ?: return 0
            return columnsBeforeRows.getOrNull(source) ?: 0
        }

        /** The grid column, counted from 0, in which a cell of [edit] starts. */
        fun columnOf(edit: TableEdit, row: Int, col: Int): Int =
            columnsBefore(edit, row) + (0 until col).sumOf { spanOf(edit, row, it) }

        /** The grid columns of the widest row of [edit]. */
        fun columnCount(edit: TableEdit): Int = edit.rows.indices.maxOfOrNull { row ->
            columnsBefore(edit, row) + edit.rows[row].indices.sumOf { spanOf(edit, row, it) }
        } ?: 0

        /** The direction of a cell of [edit], this table as edited. */
        fun isCellRightToLeft(edit: TableEdit, row: Int, col: Int): Boolean {
            val (sourceRow, sourceCell) = WordTables.formatSourceOf(edit, row, col) ?: return rightToLeft
            val cells = cellsRightToLeft.getOrNull(sourceRow) ?: return rightToLeft
            return cells.getOrNull(sourceCell.coerceAtMost(cells.lastIndex)) ?: rightToLeft
        }
    }

    /** A cell of the file: its row, and its place in that row. */
    data class CellRef(val row: Int, val cell: Int)

    /** A cell added to the row [row] of the file, between the cells of the file nearest to it. */
    data class AddedCell(val row: Int, val before: CellRef?, val after: CellRef?)

    /**
     * A locked content control of a table. [cells] are those it wraps or sits in, [rows] the rows
     * it wraps, and [repeats] marks a repeating section or one of its items, which a row added
     * beside them repeats.
     */
    data class TableControl(
        val cells: Set<CellRef>,
        val rows: Set<Int>,
        val keepsContent: Boolean,
        val keepsItself: Boolean,
        val repeats: Boolean,
    ) {
        /** Locked content goes only with the whole control, and a locked control keeps at least one of its cells. */
        fun allowsRemovals(kept: Set<CellRef>): Boolean {
            val removed = cells.count { it !in kept }
            val gone = removed == cells.size
            if (keepsContent && removed > 0 && !gone) return false
            return !(keepsItself && gone)
        }

        /**
         * Whether everything added falls outside locked content. [addedRows] names each added row by
         * the rows of the file before and after it.
         */
        fun allowsAdditions(addedRows: List<Pair<Int?, Int?>>, addedCells: List<AddedCell>): Boolean {
            if (!keepsContent) return true
            return addedRows.none { (before, after) -> before in rows && after in rows || repeats && (before ?: after) in rows } &&
                addedCells.none { it.row in rows || it.before in cells && it.after in cells }
        }
    }

    /**
     * A table as edited. [rowSources] and [cellSources] say which row of the file, and which cell
     * of that row, each entry came from; null marks one the user added.
     */
    data class TableEdit(
        val rows: List<List<String>>,
        val rowSources: List<Int?>,
        val cellSources: List<List<Int?>>,
    ) {
        fun setCell(row: Int, col: Int, text: String): TableEdit =
            copy(rows = rows.mapIndexed { r, cells -> if (r == row) cells.mapIndexed { c, old -> if (c == col) text else old } else cells })

        fun insertRow(at: Int): TableEdit {
            val width = rows.getOrNull((at - 1).coerceAtLeast(0))?.size ?: 1
            return TableEdit(rows.inserted(at, List(width) { "" }), rowSources.inserted(at, null), cellSources.inserted(at, List(width) { null }))
        }

        fun deleteRow(at: Int): TableEdit = TableEdit(rows.without(at), rowSources.without(at), cellSources.without(at))

        fun insertColumn(at: Int): TableEdit =
            copy(rows = rows.map { it.inserted(at, "") }, cellSources = cellSources.map { it.inserted(at, null) })

        fun deleteColumn(at: Int): TableEdit =
            copy(rows = rows.map { it.without(at) }, cellSources = cellSources.map { it.without(at) })

        private fun <T> List<T>.inserted(at: Int, value: T): List<T> = toMutableList().also { it.add(at.coerceIn(0, size), value) }

        private fun <T> List<T>.without(at: Int): List<T> = filterIndexed { i, _ -> i != at }

        companion object {
            /** A grid exactly as the file holds it. */
            fun of(rows: List<List<String>>) = TableEdit(rows, rows.indices.toList(), rows.map { it.indices.toList() })
        }
    }

    /** An embedded raster image from the document. */
    data class ImageBlock(val bytes: ByteArray, val fileName: String? = null) : Block {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ImageBlock) return false
            return bytes.contentEquals(other.bytes) && fileName == other.fileName
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + (fileName?.hashCode() ?: 0)
    }

    /** Passthrough for unmodeled XML structures. Never rewritten. */
    data object OpaqueBlock : Block

    /** Parsed document representation. */
    data class Parsed(val blocks: List<Block>)

    fun read(bytes: ByteArray): Parsed {
        XWPFDocument(ByteArrayInputStream(bytes)).use { doc ->
            val blocks = ArrayList<Block>(blocksOf(doc).map { it.second })
            if (blocks.isEmpty()) {
                blocks.add(ParagraphBlock(ParaProps(), listOf(Run("")), editable = true))
            }
            return Parsed(blocks)
        }
    }

    /**
     * Each block with the body element it shows. A paragraph with pictures gives a block for each
     * picture as well as its own, so a block's position is not its element's. Read and write both
     * go through this: an edit is addressed by block position.
     */
    private fun blocksOf(doc: XWPFDocument): List<Pair<IBodyElement, Block>> {
        val blocks = ArrayList<Pair<IBodyElement, Block>>()
        val direction = directionOf(doc)
        for (element in doc.bodyElements) {
            when (element) {
                is XWPFParagraph -> {
                    val images = extractPictures(element)
                    images.forEach { blocks.add(element to it) }
                    val para = readParagraph(element, direction)
                    if (para.text.isNotEmpty() || images.isEmpty()) {
                        blocks.add(element to para)
                    }
                }
                is XWPFTable -> blocks.add(element to WordTables.read(element.ctTbl.domNode as Element, direction))
                else -> blocks.add(element to OpaqueBlock)
            }
        }
        return blocks
    }

    private fun directionOf(doc: XWPFDocument) = WordDirection(doc.styles?.ctStyles?.domNode as? Element)

    /**
     * Applies paragraph edits, property changes, and table modifications to the document.
     */
    fun applyEditsAndSerialize(
        originalBytes: ByteArray,
        edits: Map<Int, List<Run>> = emptyMap(),
        paraProps: Map<Int, ParaPropsUpdate> = emptyMap(),
        tableEdits: Map<Int, TableEdit> = emptyMap(),
    ): ByteArray {
        XWPFDocument(ByteArrayInputStream(originalBytes)).use { doc ->
            var entries = blocksOf(doc)
            val direction = directionOf(doc)
            val allParaIndices = (edits.keys + paraProps.keys).distinct()
            // A document with no body shows one empty paragraph; editing it creates it.
            if (entries.isEmpty() && 0 in allParaIndices) {
                doc.createParagraph()
                entries = blocksOf(doc)
            }

            // Apply paragraph run edits and property changes
            for (index in allParaIndices) {
                val (element, block) = entries[index]
                check(block is ParagraphBlock) { "Block $index is not a paragraph" }
                val paragraph = element as XWPFParagraph

                // Update the text and character styles
                edits[index]?.let { writeRuns(paragraph, it) }

                // Update paragraph-level properties if modified
                paraProps[index]?.let { update ->
                    update.align?.let { paragraph.alignment = mapAlignment(it) }
                    update.indentTwips?.let { setIndent(paragraph, it.coerceAtLeast(0)) }
                    update.kind?.let {
                        val styleName = when (it) {
                            Kind.TITLE -> "Title"
                            Kind.HEADING1 -> "Heading1"
                            Kind.HEADING2 -> "Heading2"
                            Kind.BODY -> "Normal"
                        }
                        paragraph.style = styleName
                        // The direction belongs to the text, so it stays when the style that gave it goes.
                        if (direction.isParagraphRightToLeft(paragraph.ctp.domNode as Element) != block.props.rightToLeft) {
                            val properties = paragraph.ctp.pPr
                            (if (properties.isSetBidi) properties.bidi else properties.addNewBidi()).`val` = block.props.rightToLeft
                        }
                    }
                    update.listType?.let { listType ->
                        when (listType) {
                            ListType.NONE -> paragraph.numID = null
                            ListType.BULLET -> {
                                ensureNumbering(doc)
                                paragraph.setNumID(BigInteger.valueOf(1))
                                paragraph.setNumILvl(BigInteger.ZERO)
                            }
                            ListType.NUMBER -> {
                                ensureNumbering(doc)
                                paragraph.setNumID(BigInteger.valueOf(2))
                                paragraph.setNumILvl(BigInteger.ZERO)
                            }
                        }
                    }
                }
            }

            // Apply table cell and structural edits
            val placeholderStyles = WordControls.placeholderStyles(doc.styles?.ctStyles?.domNode as? Element)
            for ((index, edit) in tableEdits) {
                val table = entries[index].first as XWPFTable
                WordTables.write(table.ctTbl.domNode as Element, edit, direction, placeholderStyles)
            }

            ByteArrayOutputStream().use { out ->
                doc.write(out)
                return out.toByteArray()
            }
        }
    }

    // ---- Read Helpers -------------------------------------------------------

    private fun indentElement(paragraph: XWPFParagraph) =
        WordXml.child(paragraph.ctp.domNode as Element, "pPr")?.let { WordXml.child(it, "ind") }

    /**
     * The leading indent in twips, which a file names `w:start` or, in the older form, `w:left`.
     * A value the schema does not allow counts as no indent.
     */
    private fun indentOf(paragraph: XWPFParagraph): Int {
        val element = indentElement(paragraph) ?: return 0
        val value = WordXml.attribute(element, "start") ?: WordXml.attribute(element, "left") ?: return 0
        return twipsOf(value) ?: 0
    }

    /** A signed twips measure: a whole number of twips, or a number with a unit (`1.27cm`, `0.5in`). */
    private fun twipsOf(value: String): Int? {
        value.toIntOrNull()?.let { return it }
        val unit = TWIPS_PER_UNIT.keys.firstOrNull { value.endsWith(it) } ?: return null
        val number = value.dropLast(unit.length).toDoubleOrNull() ?: return null
        return Math.round(number * TWIPS_PER_UNIT.getValue(unit)).toInt()
    }

    private fun paragraphProperty(paragraph: XWPFParagraph, name: String): Element? =
        WordXml.child(paragraph.ctp.domNode as Element, "pPr")?.let { WordXml.child(it, name) }

    private fun valueOf(element: Element?, name: String): String? =
        element?.let { WordXml.child(it, name) }?.let { WordXml.attribute(it, "val") }

    /** `w:jc`, read as the four alignments the editor offers; a value it does not know reads as start. */
    private fun alignmentOf(paragraph: XWPFParagraph): Align =
        when (paragraphProperty(paragraph, "jc")?.let { WordXml.attribute(it, "val") }) {
            "center" -> Align.CENTER
            "right", "end" -> Align.END
            "both", "distribute" -> Align.JUSTIFY
            else -> Align.START
        }

    /**
     * The list a paragraph is in, from its `w:numPr`. A list number of 0 takes the paragraph out of
     * any list, and a number the schema does not allow (`w:val=""`) is read the same way. A missing
     * or unreadable level is level 0. A list whose level format the file does not give is numbered.
     */
    private fun listTypeOf(paragraph: XWPFParagraph): ListType {
        val numbering = paragraphProperty(paragraph, "numPr")
        val number = valueOf(numbering, "numId")?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 } ?: return ListType.NONE
        val level = valueOf(numbering, "ilvl")?.toBigIntegerOrNull() ?: BigInteger.ZERO
        val format = levelFormat(paragraph.document, number, level)
        return if (format.equals("bullet", ignoreCase = true)) ListType.BULLET else ListType.NUMBER
    }

    /** The `w:numFmt` of [level] in the abstract list that list [number] uses, or null where the file has none. */
    private fun levelFormat(doc: XWPFDocument, number: BigInteger, level: BigInteger): String? {
        val numbering = doc.numbering ?: return null
        val list = numbering.getNum(number)?.ctNum?.domNode as? Element ?: return null
        val abstractId = valueOf(list, "abstractNumId")?.toBigIntegerOrNull() ?: return null
        val abstract = numbering.getAbstractNum(abstractId)?.ctAbstractNum?.domNode as? Element ?: return null
        val levelElement = WordXml.children(abstract, "lvl")
            .firstOrNull { WordXml.attribute(it, "ilvl")?.toBigIntegerOrNull() == level } ?: return null
        return valueOf(levelElement, "numFmt")
    }

    /** Sets the leading indent under the name or names the paragraph already uses, so the two cannot disagree. */
    private fun setIndent(paragraph: XWPFParagraph, twips: Int) {
        val element = indentElement(paragraph)
        if (element == null || WordXml.attribute(element, "start") == null) {
            paragraph.indentationLeft = twips
            return
        }
        WordXml.setAttribute(element, "start", twips.toString())
        if (WordXml.attribute(element, "left") != null) paragraph.indentationLeft = twips
    }

    private fun readParagraph(p: XWPFParagraph, direction: WordDirection): ParagraphBlock {
        val runs = WordText.runsOf(p.ctp.domNode as Element).map { Run(WordText.read(it), WordText.styleOf(it)) }
        val merged = collapse(runs).ifEmpty { listOf(Run("")) }
        val indent = indentOf(p).coerceAtLeast(0)
        val props = ParaProps(
            kind = kindOf(p.style),
            styleId = p.style,
            align = alignmentOf(p),
            listType = listTypeOf(p),
            indentTwips = indent,
            rightToLeft = direction.isParagraphRightToLeft(p.ctp.domNode as Element),
        )
        return ParagraphBlock(props, merged, editable = true)
    }

    private fun extractPictures(p: XWPFParagraph): List<ImageBlock> {
        val list = ArrayList<ImageBlock>()
        for (r in p.runs) {
            val pics = r.embeddedPictures ?: continue
            for (pic in pics) {
                val data = pic.pictureData?.data
                if (data != null && data.isNotEmpty()) {
                    list.add(ImageBlock(data, pic.pictureData?.fileName))
                }
            }
        }
        return list
    }

    private fun kindOf(styleId: String?): Kind {
        val s = styleId ?: return Kind.BODY
        return when {
            s.contains("Title", ignoreCase = true) -> Kind.TITLE
            s.contains("Heading1", ignoreCase = true) || s.contains("Heading 1", ignoreCase = true) -> Kind.HEADING1
            s.contains("Heading", ignoreCase = true) -> Kind.HEADING2
            else -> Kind.BODY
        }
    }

    private fun collapse(runs: List<Run>): List<Run> {
        val out = ArrayList<Run>()
        for (run in runs) {
            if (run.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.style == run.style) {
                out[out.size - 1] = last.copy(text = last.text + run.text)
            } else {
                out.add(run)
            }
        }
        return out
    }

    // ---- Write Helpers ------------------------------------------------------

    private fun writeRuns(p: XWPFParagraph, runs: List<Run>) {
        val styles = runs.flatMap { run -> List(run.text.length) { run.style } }
        WordText.write(listOf(p.ctp.domNode as Element), runs.joinToString("") { it.text }, styles)
    }

    private fun mapAlignment(align: Align): ParagraphAlignment = when (align) {
        Align.START -> ParagraphAlignment.LEFT
        Align.CENTER -> ParagraphAlignment.CENTER
        Align.END -> ParagraphAlignment.RIGHT
        Align.JUSTIFY -> ParagraphAlignment.BOTH
    }

    private fun ensureNumbering(doc: XWPFDocument) {
        try {
            if (doc.numbering == null) {
                doc.createNumbering()
            }
        } catch (_: Exception) {
            // Ignore numbering creation if already present or unsupported in isolated doc
        }
    }
}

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

    /** Paragraph styles, mapped to standard display metrics. */
    enum class Kind { TITLE, HEADING1, HEADING2, BODY }

    /** Text alignment options. */
    enum class Align { START, CENTER, END, JUSTIFY }

    /** List formatting options. */
    enum class ListType { NONE, BULLET, NUMBER }

    /**
     * Character-level formatting for a run. Null fields inherit the paragraph / style default.
     */
    data class RunStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val sizePt: Float? = null,
        val colorHex: String? = null,
        val fontFamily: String? = null,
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
    ) : Block {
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
            for ((index, edit) in tableEdits) {
                val table = entries[index].first as XWPFTable
                WordTables.write(table.ctTbl.domNode as Element, edit, direction)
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

    /** The leading indent, which a file names `w:start` or, in the older form, `w:left`. */
    private fun indentOf(paragraph: XWPFParagraph): Int =
        indentElement(paragraph)?.let { WordXml.attribute(it, "start") }?.toIntOrNull() ?: paragraph.indentationLeft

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
        val align = when (p.alignment) {
            ParagraphAlignment.CENTER -> Align.CENTER
            ParagraphAlignment.RIGHT, ParagraphAlignment.END -> Align.END
            ParagraphAlignment.BOTH, ParagraphAlignment.DISTRIBUTE -> Align.JUSTIFY
            else -> Align.START
        }
        val listType = when {
            p.numID == null -> ListType.NONE
            p.numFmt.equals("bullet", ignoreCase = true) -> ListType.BULLET
            else -> ListType.NUMBER
        }
        val indent = indentOf(p).coerceAtLeast(0)
        val props = ParaProps(
            kind = kindOf(p.style),
            styleId = p.style,
            align = align,
            listType = listType,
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

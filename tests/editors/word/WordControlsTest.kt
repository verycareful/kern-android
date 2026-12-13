package dev.kern.editors.word

import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFStyle
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream

/** Content controls in and around the rows and cells of a table. */
class WordControlsTest {

    private fun sdt(properties: String, content: String) =
        "<w:sdt><w:sdtPr>$properties</w:sdtPr><w:sdtContent>$content</w:sdtContent></w:sdt>"

    private fun id(value: Int) = "<w:id w:val=\"$value\"/>"

    private fun lock(value: String) = "<w:lock w:val=\"$value\"/>"

    private val section = "<w15:repeatingSection/>"
    private val item = "<w15:repeatingSectionItem/>"
    private val binding = "w:xpath=\"/a\" w:storeItemID=\"{00000000-0000-0000-0000-000000000001}\""

    private fun cellOf(text: String) = cell(para(text))

    private fun row(vararg content: String) = "<w:tr>${content.joinToString("")}</w:tr>"

    private fun tableOf(columns: Int, vararg content: String) =
        docx("<w:tbl><w:tblPr/><w:tblGrid>${"<w:gridCol/>".repeat(columns)}</w:tblGrid>${content.joinToString("")}</w:tbl>")

    /** The saved table: `[cell,cell]` is a row and `{...}` a content control. */
    private fun shape(bytes: ByteArray): String = XWPFDocument(ByteArrayInputStream(bytes)).use { doc ->
        shape(doc.tables.single().ctTbl.domNode as Element, " ")
    }

    private fun shape(parent: Element, separator: String): String = WordXml.elements(parent).mapNotNull { child ->
        when (child.localName) {
            "tr" -> "[" + shape(child, ",") + "]"
            "tc" -> shape(child, "")
            "p" -> textOf(child)
            "sdt" -> "{" + WordXml.child(child, "sdtContent")?.let { shape(it, separator) }.orEmpty() + "}"
            "tblPr", "tblGrid", "trPr", "tcPr", "sdtPr", "sdtEndPr" -> null
            else -> child.localName
        }
    }.joinToString(separator)

    private fun textOf(paragraph: Element): String {
        val nodes = paragraph.getElementsByTagNameNS("*", "t")
        return (0 until nodes.length).joinToString("") { nodes.item(it).firstChild?.nodeValue.orEmpty() }
    }

    private fun ids(bytes: ByteArray) = Regex("<w:id w:val=\"(-?\\d+)\"/>").findAll(body(bytes)).map { it.groupValues[1] }.toList()

    private fun edit(bytes: ByteArray) = WordDocument.TableEdit.of(table(bytes).rows)

    private fun readOnly(bytes: ByteArray): List<List<Boolean>> {
        val block = table(bytes)
        val edit = edit(bytes)
        return edit.rows.indices.map { r -> edit.rows[r].indices.map { c -> block.isReadOnly(edit, r, c) } }
    }

    private fun insertableRows(bytes: ByteArray) =
        edit(bytes).let { edit -> (0..edit.rows.size).filter { table(bytes).canInsertRow(edit, it) } }

    private fun deletableRows(bytes: ByteArray) =
        edit(bytes).let { edit -> edit.rows.indices.filter { table(bytes).canDeleteRow(edit, it) } }

    private fun insertableColumns(bytes: ByteArray) =
        edit(bytes).let { edit -> (0..edit.rows.first().size).filter { table(bytes).canInsertColumn(edit, it) } }

    private fun deletableColumns(bytes: ByteArray) =
        edit(bytes).let { edit -> edit.rows.first().indices.filter { table(bytes).canDeleteColumn(edit, it) } }

    // ---- Reading and editing through a control -----------------------------

    private fun wrapped() = tableOf(
        3,
        row(cellOf("a"), sdt(id(1), cellOf("b")), cellOf("c")),
        sdt(id(2), row(cellOf("d"), cellOf("e"), cellOf("f"))),
    )

    @Test
    fun wrappedCellsAndRows_areReadInTheirPlaces() {
        val block = table(wrapped())
        assertEquals(listOf(listOf("a", "b", "c"), listOf("d", "e", "f")), block.rows)
        assertEquals(false to false, block.rowsLocked to block.columnsLocked)
    }

    @Test
    fun editingThroughAControl_keepsTheControlAsItWas() {
        val saved = saveTable(wrapped()) { it.setCell(0, 1, "B").setCell(1, 0, "D") }
        assertEquals("[a,{B},c] {[D,e,f]}", shape(saved))
        for (control in listOf(1, 2)) assertTrue(body(saved), body(saved).contains("<w:sdtPr>${id(control)}</w:sdtPr>"))
    }

    @Test
    fun controlAroundTheParagraphsOfACell_isReadAndEditedThroughIt() {
        val original = tableOf(1, row(cell(sdt(id(1), para("boxed")))))
        assertEquals(listOf(listOf("boxed")), table(original).rows)
        assertEquals("[{typed}]", shape(saveTable(original) { it.setCell(0, 0, "typed") }))
    }

    @Test
    fun joiningParagraphsAcrossAControl_leavesNoEmptyControl() {
        val original = tableOf(1, row(cell(para("a") + sdt(id(1), para("b")))))
        assertEquals(listOf(listOf("a\nb")), table(original).rows)
        assertEquals("[ab]", shape(saveTable(original) { it.setCell(0, 0, "ab") }))
    }

    @Test
    fun joiningParagraphs_keepsAControlThatCannotBeDeleted() {
        val original = tableOf(1, row(cell(para("a") + sdt(id(1) + lock("sdtLocked"), para("b")))))
        assertEquals("[ab{}]", shape(saveTable(original) { it.setCell(0, 0, "ab") }))
    }

    // ---- Adding and deleting ------------------------------------------------

    @Test
    fun rowAddedNextToAControl_isPlainAndOutsideIt() {
        val original = tableOf(2, row(cellOf("a"), sdt(id(1), cellOf("b"))), sdt(id(2), row(cellOf("d"), cellOf("e"))))
        assertEquals("[a,{b}] [n,] {[d,e]}", shape(saveTable(original) { it.insertRow(1).setCell(1, 0, "n") }))
        val after = saveTable(original) { it.insertRow(2) }
        assertEquals("[a,{b}] {[d,e]} [,]", shape(after))
        assertEquals(listOf("1", "2"), ids(after))
    }

    @Test
    fun columnAddedNextToAWrappedCell_isPlainAndOutsideIt() {
        val original = tableOf(3, row(cellOf("a"), sdt(id(1), cellOf("b")), cellOf("c")))
        assertEquals("[a,,{b},c]", shape(saveTable(original) { it.insertColumn(1) }))
        assertEquals("[a,{b},,c]", shape(saveTable(original) { it.insertColumn(2) }))
    }

    @Test
    fun rowOrCellAddedInsideOneControl_staysInsideIt() {
        val rows = tableOf(1, sdt(id(1), row(cellOf("a")) + row(cellOf("b"))))
        assertEquals("{[a] [] [b]}", shape(saveTable(rows) { it.insertRow(1) }))
        val cells = tableOf(2, row(sdt(id(1), cellOf("a") + cellOf("b"))))
        assertEquals("[{a,,b}]", shape(saveTable(cells) { it.insertColumn(1) }))
    }

    private fun repeating(sectionProperties: String = "") = tableOf(
        1,
        row(cellOf("h")),
        sdt(id(1) + section + sectionProperties, sdt(id(2) + item, row(cellOf("one"))) + sdt(id(3) + item, row(cellOf("two")))),
        row(cellOf("f")),
    )

    @Test
    fun rowAddedInARepeatingSection_isANewItemWithItsOwnId() {
        val last = saveTable(repeating()) { it.insertRow(3) }
        assertEquals("[h] {{[one]} {[two]} {[]}} [f]", shape(last))
        assertEquals(4, ids(last).toSet().size)
        assertEquals(3, Regex("<w15:repeatingSectionItem/>").findAll(body(last)).count())
        assertEquals("[h] {{[one]} {[]} {[two]}} [f]", shape(saveTable(repeating()) { it.insertRow(2) }))
        assertEquals("[h] [] {{[one]} {[two]}} [f]", shape(saveTable(repeating()) { it.insertRow(1) }))
    }

    @Test
    fun rowsAddedOneAfterAnother_areEachAnItem() {
        val saved = saveTable(repeating()) { it.insertRow(3).insertRow(4) }
        assertEquals("[h] {{[one]} {[two]} {[]} {[]}} [f]", shape(saved))
        assertEquals(5, ids(saved).toSet().size)
    }

    @Test
    fun deletingAWrappedCellOrRow_removesItsControlAndKeepsItsMarkers() {
        val cells = tableOf(3, row(cellOf("a"), sdt(id(1), cellOf("b")), cellOf("c")))
        assertEquals("[a,c]", shape(saveTable(cells) { it.deleteColumn(1) }))
        val marked = "<w:bookmarkStart w:id=\"9\" w:name=\"m\"/>" + row(cellOf("b")) + "<w:bookmarkEnd w:id=\"9\"/>"
        val rows = tableOf(1, row(cellOf("a")), sdt(id(1), marked), row(cellOf("c")))
        assertEquals("[a] bookmarkStart bookmarkEnd [c]", shape(saveTable(rows) { it.deleteRow(1) }))
        val only = tableOf(1, sdt(id(1) + section, sdt(id(2) + item, row(cellOf("a")))), row(cellOf("b")))
        assertEquals("[b]", shape(saveTable(only) { it.deleteRow(0) }))
    }

    @Test
    fun deletingOneOfTheCellsOfAControl_keepsTheControl() {
        val original = tableOf(2, row(sdt(id(1), cellOf("a") + cellOf("b"))))
        assertEquals("[{b}]", shape(saveTable(original) { it.deleteColumn(0) }))
    }

    // ---- Locks, bindings and checkboxes -------------------------------------

    @Test
    fun aContentLock_makesItsCellsReadOnly() {
        val original = tableOf(
            4,
            row(
                sdt(lock("contentLocked"), cellOf("a")),
                cell(sdt(lock("sdtContentLocked"), para("b"))),
                sdt(lock("sdtLocked"), cellOf("c")),
                sdt(lock("unlocked"), cellOf("d")),
            ),
            sdt(lock("contentLocked"), row(cellOf("e"), cellOf("f"), cellOf("g"), cellOf("h"))),
        )
        assertEquals(listOf(listOf(true, true, false, false), listOf(true, true, true, true)), readOnly(original))
    }

    @Test
    fun boundAndCheckboxControls_makeTheirCellsReadOnly() {
        val box = "<w:sdt><w:sdtPr><w14:checkbox><w14:checked w14:val=\"0\"/></w14:checkbox></w:sdtPr>" +
            "<w:sdtContent><w:r><w:t>☐</w:t></w:r></w:sdtContent></w:sdt>"
        val original = tableOf(
            4,
            row(
                cell("<w:p>$box<w:r><w:t> Yes</w:t></w:r></w:p>"),
                sdt("<w:dataBinding $binding/>", cellOf("b")),
                cell("<w:p>" + sdt("<w:dataBinding $binding/>", "<w:r><w:t>c</w:t></w:r>") + "</w:p>"),
                cell("<w:p>" + sdt(id(1), "<w:r><w:t>d</w:t></w:r>") + "</w:p>"),
            ),
        )
        assertEquals(listOf(listOf(true, true, true, false)), readOnly(original))
        assertThrows(IllegalStateException::class.java) { saveTable(original) { it.setCell(0, 1, "x") } }
        assertEquals("[☐ Yes,{b},c,x]", shape(saveTable(original) { it.setCell(0, 3, "x") }))
    }

    @Test
    fun aControlThatCannotBeDeleted_keepsItsRowAndColumn() {
        val original = tableOf(
            2,
            row(cellOf("a"), sdt(lock("sdtLocked"), cellOf("b"))),
            sdt(lock("sdtLocked"), row(cellOf("c"), cellOf("d"))),
            row(cellOf("e"), cellOf("f")),
        )
        assertEquals(listOf(2), deletableRows(original))
        assertEquals(listOf(0), deletableColumns(original))
        assertThrows(IllegalStateException::class.java) { saveTable(original) { it.deleteRow(1) } }
    }

    @Test
    fun aControlThatCannotBeDeleted_keepsTheLastOfItsRows() {
        val original = tableOf(1, sdt(lock("sdtLocked"), row(cellOf("a")) + row(cellOf("b"))), row(cellOf("c")))
        val block = table(original)
        assertEquals(listOf(0, 1, 2), deletableRows(original))
        assertEquals(listOf(1), edit(original).deleteRow(0).let { left -> left.rows.indices.filter { block.canDeleteRow(left, it) } })
    }

    @Test
    fun lockedContents_goOnlyWithTheirWholeControl() {
        val alone = tableOf(1, sdt(lock("contentLocked"), row(cellOf("a"))), row(cellOf("b")))
        assertEquals(listOf(0, 1), deletableRows(alone))
        val shared = tableOf(1, sdt(lock("contentLocked"), row(cellOf("a")) + row(cellOf("b"))), row(cellOf("c")))
        assertEquals(listOf(2), deletableRows(shared))
        val frozen = tableOf(1, sdt(lock("sdtContentLocked"), row(cellOf("a"))), row(cellOf("b")))
        assertEquals(listOf(1), deletableRows(frozen))
    }

    @Test
    fun nothingIsAddedInsideLockedContents() {
        val rows = tableOf(2, sdt(lock("contentLocked"), row(cellOf("a"), cellOf("x")) + row(cellOf("b"), cellOf("y"))))
        assertEquals(listOf(0, 2), insertableRows(rows))
        assertEquals(emptyList<Int>(), insertableColumns(rows))
        assertEquals(emptyList<Int>(), deletableColumns(rows))
        assertThrows(IllegalStateException::class.java) { saveTable(rows) { it.insertRow(1) } }
        assertEquals(listOf(0, 1, 4), insertableRows(repeating(lock("contentLocked"))))
    }

    @Test
    fun aRepeatingItemWithLockedContents_isNotRepeated() {
        val original = tableOf(
            1,
            row(cellOf("h")),
            sdt(section, sdt(id(2) + item + lock("contentLocked"), row(cellOf("one")))),
        )
        assertEquals(listOf(0, 1), insertableRows(original))
    }

    @Test
    fun aBoundRepeatingSection_keepsTheRowsOfItsTable() {
        val original = repeating("<w15:dataBinding $binding/>")
        assertEquals(emptyList<Int>(), insertableRows(original))
        assertEquals(emptyList<Int>(), deletableRows(original))
        assertEquals(listOf(listOf(false), listOf(true), listOf(true), listOf(false)), readOnly(original))
    }

    // ---- Placeholder text ---------------------------------------------------

    private fun placeholder(text: String, style: String = "PlaceholderText") = sdt(
        "<w:showingPlcHdr/>",
        cell("<w:p><w:r><w:rPr><w:rStyle w:val=\"$style\"/></w:rPr><w:t>$text</w:t></w:r></w:p>"),
    )

    @Test
    fun typingOverAPlaceholder_makesItOrdinaryText() {
        val original = tableOf(2, row(placeholder("first"), placeholder("second")))
        val saved = body(saveTable(original) { it.setCell(0, 0, "Ada") })
        assertEquals(1, Regex("<w:showingPlcHdr/>").findAll(saved).count())
        assertEquals(1, Regex("PlaceholderText").findAll(saved).count())
        assertTrue(saved, saved.indexOf("PlaceholderText") > saved.indexOf("Ada"))
    }

    @Test
    fun thePlaceholderStyle_isFoundByItsNameWhateverItsId() {
        val cells = "<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/></w:tblGrid>${row(placeholder("first", "a3"))}</w:tbl>"
        val original = docx(cells) {
            val style = CTStyle.Factory.newInstance()
            style.styleId = "a3"
            style.addNewName().`val` = "Placeholder Text"
            createStyles().addStyle(XWPFStyle(style))
        }
        assertFalse(body(saveTable(original) { it.setCell(0, 0, "Ada") }).contains("a3"))
    }

    @Test
    fun aCellCopiedFromAPlaceholder_takesNoPlaceholderStyle() {
        val original = tableOf(1, row(placeholder("first")))
        val saved = body(saveTable(original) { it.insertColumn(1).setCell(0, 1, "new") })
        assertEquals(1, Regex("PlaceholderText").findAll(saved).count())
    }
}

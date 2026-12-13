package dev.kern.editors.word

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.xmlbeans.XmlOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyles
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl

/**
 * Word saves a paragraph's direction as `w:bidi` and a table's as `w:bidiVisual`, on the element or
 * in its style. `w:jc` names the leading and trailing side: `left` is the right one in a right to
 * left paragraph.
 */
class WordDirectionTest {

    private val contentOnly = XmlOptions().setLoadReplaceDocumentElement(null)

    private fun docx(styles: String? = null, build: XWPFDocument.() -> Unit): ByteArray = XWPFDocument().use { doc ->
        if (styles != null) doc.createStyles().setStyles(CTStyles.Factory.parse("""<w:styles xmlns:w="$W">$styles</w:styles>""", contentOnly))
        doc.build()
        ByteArrayOutputStream().also { doc.write(it) }.toByteArray()
    }

    private fun XWPFDocument.paragraph(properties: String, text: String = "שלום") {
        createParagraph().ctp.set(
            CTP.Factory.parse("""<w:p xmlns:w="$W"><w:pPr>$properties</w:pPr><w:r><w:t>$text</w:t></w:r></w:p>""", contentOnly),
        )
    }

    private fun XWPFDocument.table(properties: String, vararg cells: String) {
        val xml = cells.joinToString("") { "<w:tc><w:p><w:pPr>$it</w:pPr><w:r><w:t>x</w:t></w:r></w:p></w:tc>" }
        createTable().ctTbl.set(
            CTTbl.Factory.parse("""<w:tbl xmlns:w="$W"><w:tblPr>$properties</w:tblPr><w:tr>$xml</w:tr></w:tbl>""", contentOnly),
        )
    }

    private fun paragraphs(bytes: ByteArray) = WordDocument.read(bytes).blocks.filterIsInstance<WordDocument.ParagraphBlock>()

    private fun directions(bytes: ByteArray) = paragraphs(bytes).map { it.props.rightToLeft }

    private fun table(bytes: ByteArray) = WordDocument.read(bytes).blocks.filterIsInstance<WordDocument.TableBlock>().single()

    private fun <T> saved(bytes: ByteArray, look: (XWPFParagraph) -> T): T =
        XWPFDocument(ByteArrayInputStream(bytes)).use { look(it.paragraphs[0]) }

    @Test
    fun aParagraph_readsInItsOwnDirection() {
        val bytes = docx {
            paragraph("<w:bidi/>")
            paragraph("""<w:bidi w:val="0"/>""")
            paragraph("")
        }
        assertEquals(listOf(true, false, false), directions(bytes))
    }

    @Test
    fun aParagraph_inheritsTheDirectionOfItsStyleChain() {
        val bytes = docx(
            """<w:style w:type="paragraph" w:styleId="Base"><w:pPr><w:bidi/></w:pPr></w:style>
               <w:style w:type="paragraph" w:styleId="Child"><w:basedOn w:val="Base"/></w:style>
               <w:style w:type="paragraph" w:styleId="Off"><w:basedOn w:val="Base"/><w:pPr><w:bidi w:val="0"/></w:pPr></w:style>""",
        ) {
            paragraph("""<w:pStyle w:val="Child"/>""")
            paragraph("""<w:pStyle w:val="Off"/>""")
            paragraph("""<w:pStyle w:val="Child"/><w:bidi w:val="0"/>""")
        }
        assertEquals(listOf(true, false, false), directions(bytes))
    }

    @Test
    fun aParagraphWithNoStyle_takesTheDefaultStyle_thenTheDocumentDefaults() {
        val byStyle = docx("""<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:pPr><w:bidi/></w:pPr></w:style>""") { paragraph("") }
        assertEquals(listOf(true), directions(byStyle))
        val byDefaults = docx("""<w:docDefaults><w:pPrDefault><w:pPr><w:bidi/></w:pPr></w:pPrDefault></w:docDefaults>""") { paragraph("") }
        assertEquals(listOf(true), directions(byDefaults))
    }

    @Test
    fun aStyleBasedOnItself_isReadOnce() {
        val bytes = docx("""<w:style w:type="paragraph" w:styleId="Loop"><w:basedOn w:val="Loop"/></w:style>""") {
            paragraph("""<w:pStyle w:val="Loop"/>""")
        }
        assertEquals(listOf(false), directions(bytes))
    }

    @Test
    fun changingTheStyle_keepsADirectionTheOldStyleGave() {
        val bytes = docx("""<w:style w:type="paragraph" w:styleId="Rtl"><w:pPr><w:bidi/></w:pPr></w:style>""") {
            paragraph("""<w:pStyle w:val="Rtl"/>""")
        }
        val out = WordDocument.applyEditsAndSerialize(
            bytes,
            paraProps = mapOf(0 to WordDocument.ParaPropsUpdate(kind = WordDocument.Kind.HEADING1)),
        )
        assertEquals(listOf(true), directions(out))
        assertEquals("Heading1", saved(out) { it.style })
    }

    @Test
    fun anEditThatKeepsTheDirection_writesNone() {
        val out = WordDocument.applyEditsAndSerialize(
            docx { paragraph("") },
            paraProps = mapOf(0 to WordDocument.ParaPropsUpdate(kind = WordDocument.Kind.HEADING1)),
        )
        assertFalse(saved(out) { it.ctp.pPr.isSetBidi })
    }

    @Test
    fun theSideAnAlignmentShowsOn_followsTheDirection() {
        val ltr = WordDocument.ParaProps()
        val rtl = WordDocument.ParaProps(rightToLeft = true)
        assertEquals(WordDocument.Align.START, ltr.leftAlign)
        assertEquals(WordDocument.Align.END, ltr.rightAlign)
        assertEquals(WordDocument.Align.END, rtl.leftAlign)
        assertEquals(WordDocument.Align.START, rtl.rightAlign)
    }

    @Test
    fun aTable_readsInItsOwnDirection_orItsStyles() {
        assertTrue(table(docx { table("<w:bidiVisual/>", "") }).rightToLeft)
        assertFalse(table(docx { table("", "") }).rightToLeft)
        val styled = """<w:style w:type="table" w:styleId="T"><w:tblPr><w:bidiVisual/></w:tblPr></w:style>"""
        assertTrue(table(docx(styled) { table("""<w:tblStyle w:val="T"/>""", "") }).rightToLeft)
        assertFalse(table(docx(styled) { table("""<w:tblStyle w:val="T"/><w:bidiVisual w:val="0"/>""", "") }).rightToLeft)
    }

    @Test
    fun aCell_readsInTheDirectionOfItsText_andANewOneInItsNeighbours() {
        val block = table(docx { table("", "<w:bidi/>", "") })
        val edit = WordDocument.TableEdit.of(block.rows)
        assertEquals(listOf(true, false), listOf(0, 1).map { block.isCellRightToLeft(edit, 0, it) })
        val wider = edit.insertColumn(1)
        assertEquals(listOf(true, true, false), listOf(0, 1, 2).map { block.isCellRightToLeft(wider, 0, it) })
        val taller = edit.insertRow(1)
        assertEquals(listOf(true, false), listOf(0, 1).map { block.isCellRightToLeft(taller, 1, it) })
    }

    private companion object {
        const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    }
}

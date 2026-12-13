package dev.kern.editors.word

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.input.TextFieldValue
import org.apache.poi.common.usermodel.PictureType
import org.apache.poi.xwpf.usermodel.XWPFAbstractNum
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class WordDocumentTest {

    /** A Heading1 with a bold run, a plain body line, and a red-coloured line. */
    private fun sampleRichDocx(): ByteArray {
        val out = ByteArrayOutputStream()
        XWPFDocument().use { doc ->
            doc.createParagraph().also { p ->
                p.style = "Heading1"
                p.createRun().also { r -> r.setText("Chapter"); r.isBold = true }
            }
            doc.createParagraph().createRun().setText("First body line.")
            doc.createParagraph().createRun().also { r -> r.setText("Coloured"); r.color = "FF0000" }
            doc.write(out)
        }
        return out.toByteArray()
    }

    /** A paragraph, then a 1x1 table, then a paragraph. */
    private fun tableDocx(): ByteArray {
        val out = ByteArrayOutputStream()
        XWPFDocument().use { doc ->
            doc.createParagraph().createRun().setText("Before")
            doc.createTable().getRow(0).getCell(0).setText("Cell")
            doc.createParagraph().createRun().setText("After")
            doc.write(out)
        }
        return out.toByteArray()
    }

    private fun paragraphs(bytes: ByteArray): List<WordDocument.ParagraphBlock> =
        WordDocument.read(bytes).blocks.filterIsInstance<WordDocument.ParagraphBlock>()

    @Test
    fun read_returnsBlockTextAndCoarseKind() {
        val paras = paragraphs(sampleRichDocx())
        assertEquals("Chapter", paras[0].text)
        assertEquals(WordDocument.Kind.HEADING1, paras[0].props.kind)
        assertEquals("First body line.", paras[1].text)
        assertEquals(WordDocument.Kind.BODY, paras[1].props.kind)
    }

    @Test
    fun read_capturesRunFormatting() {
        val paras = paragraphs(sampleRichDocx())
        assertTrue("bold run captured", paras[0].runs.any { it.style.bold })
        assertEquals("FF0000", paras[2].runs.first().style.colorHex)
    }

    @Test
    fun applyEdits_replacesOnlyEditedParagraph() {
        val edited = WordDocument.applyEditsAndSerialize(
            sampleRichDocx(),
            mapOf(1 to listOf(WordDocument.Run("Edited body line."))),
        )
        val paras = paragraphs(edited)
        assertEquals("Edited body line.", paras[1].text)
        assertEquals("Chapter", paras[0].text)          // untouched
        assertEquals("Coloured", paras[2].text)          // untouched
    }

    @Test
    fun applyEdits_preservesFormattingOfUntouchedParagraphs() {
        val edited = WordDocument.applyEditsAndSerialize(
            sampleRichDocx(),
            mapOf(1 to listOf(WordDocument.Run("Edited body line."))),
        )
        val paras = paragraphs(edited)
        assertTrue("bold survives an edit elsewhere", paras[0].runs.any { it.style.bold })
        assertEquals("FF0000", paras[2].runs.first().style.colorHex)
    }

    @Test
    fun applyEdits_canApplyBoldToARun() {
        val edited = WordDocument.applyEditsAndSerialize(
            sampleRichDocx(),
            mapOf(1 to listOf(WordDocument.Run("Bolded", WordDocument.RunStyle(bold = true)))),
        )
        val p1 = paragraphs(edited)[1]
        assertEquals("Bolded", p1.text)
        assertTrue("re-read run is bold", p1.runs.all { it.style.bold })
    }

    @Test
    fun read_tableIsReadOnlyBlockAndIndexStaysStable() {
        val blocks = WordDocument.read(tableDocx()).blocks
        val tableIndex = blocks.indexOfFirst { it is WordDocument.TableBlock }
        assertTrue("a table block is present", tableIndex >= 0)
        assertEquals("Cell", (blocks[tableIndex] as WordDocument.TableBlock).rows.first().first())

        val afterIndex = blocks.indexOfLast {
            it is WordDocument.ParagraphBlock && (it as WordDocument.ParagraphBlock).text == "After"
        }
        assertTrue("paragraph after the table", afterIndex > tableIndex)

        // Editing the paragraph after the table (by its read-time index) round-trips
        // and leaves the table untouched.
        val edited = WordDocument.applyEditsAndSerialize(tableDocx(), mapOf(afterIndex to listOf(WordDocument.Run("After!"))))
        val re = WordDocument.read(edited).blocks
        assertEquals("After!", (re[afterIndex] as WordDocument.ParagraphBlock).text)
        assertEquals("Cell", (re.first { it is WordDocument.TableBlock } as WordDocument.TableBlock).rows.first().first())
    }

    @Test
    fun read_paragraphWithHyperlinkIsCapturedAndEditable() {
        val out = ByteArrayOutputStream()
        XWPFDocument().use { doc ->
            val p = doc.createParagraph()
            p.createRun().setText("See ")
            p.createHyperlinkRun("https://example.com").setText("example")
            doc.write(out)
        }
        val block = WordDocument.read(out.toByteArray()).blocks
            .filterIsInstance<WordDocument.ParagraphBlock>()
            .first()
        assertTrue("hyperlink paragraph is editable in 0.1.10+", block.editable)
        assertEquals("See example", block.text)
    }

    @Test
    fun read_emptyDocumentYieldsOneEditableParagraph() {
        val out = ByteArrayOutputStream()
        XWPFDocument().use { it.write(out) }
        val blocks = WordDocument.read(out.toByteArray()).blocks
        assertEquals(1, blocks.size)
        val only = blocks.first() as WordDocument.ParagraphBlock
        assertEquals("", only.text)
        assertTrue(only.editable)
    }

    @Test
    fun read_runWithoutExplicitSizeHasNullSize() {
        // Regression: POI getFontSizeAsDouble() returns null for size-inheriting runs;
        // reading must treat it as nullable rather than unbox it (would NPE on open).
        val paras = paragraphs(sampleRichDocx())
        assertNull(paras[1].runs.first().style.sizePt)
    }

    @Test
    fun applyEdits_canApplyParagraphAlignmentAndKind() {
        val edited = WordDocument.applyEditsAndSerialize(
            sampleRichDocx(),
            paraProps = mapOf(
                1 to WordDocument.ParaPropsUpdate(
                    kind = WordDocument.Kind.HEADING2,
                    align = WordDocument.Align.CENTER,
                    indentTwips = 720,
                ),
            ),
        )
        val paras = paragraphs(edited)
        assertEquals(WordDocument.Kind.HEADING2, paras[1].props.kind)
        assertEquals(WordDocument.Align.CENTER, paras[1].props.align)
        assertEquals(720, paras[1].props.indentTwips)
    }

    private val startIndented = "<w:p><w:pPr><w:ind w:start=\"720\"/></w:pPr><w:r><w:t>in</w:t></w:r></w:p>"

    @Test
    fun indentWrittenAsStart_isRead() {
        assertEquals(720, paragraphs(docx(startIndented)).single().props.indentTwips)
    }

    @Test
    fun changingAnIndentWrittenAsStart_changesThatAttribute() {
        val saved = WordDocument.applyEditsAndSerialize(
            docx(startIndented),
            paraProps = mapOf(0 to WordDocument.ParaPropsUpdate(indentTwips = 1080)),
        )
        assertEquals(1080, paragraphs(saved).single().props.indentTwips)
        assertTrue(body(saved), "w:start=\"1080\"" in body(saved))
        assertFalse(body(saved), "w:left=" in body(saved))
    }

    // ---- Values the schema does not allow ----------------------------------

    private fun withProperties(properties: String, text: String = "p") =
        "<w:p><w:pPr>$properties</w:pPr><w:r><w:t>$text</w:t></w:r></w:p>"

    private fun listNumber(value: String) = withProperties("<w:numPr><w:numId w:val=\"$value\"/></w:numPr>")

    @Test
    fun listNumberThatIsNotANumber_readsAsAPlainParagraph() {
        for (value in listOf("", "x", "1.5")) {
            val paragraph = paragraphs(docx(listNumber(value))).single()
            assertEquals(value, "p", paragraph.text)
            assertEquals(value, WordDocument.ListType.NONE, paragraph.props.listType)
        }
    }

    @Test
    fun listNumberZero_isNoList() {
        assertEquals(WordDocument.ListType.NONE, paragraphs(docx(listNumber("0"))).single().props.listType)
    }

    @Test
    fun editingBesideAListNumberThatIsNotANumber_leavesItAsWritten() {
        val original = docx(listNumber("") + para("other"))
        val saved = retype(original, "changed", block = 1)
        assertEquals("changed", text(saved, 1))
        assertTrue(body(saved), body(saved).startsWith(listNumber("")))
    }

    /** Gives the document list 1, a bullet list at level 0, through abstract list [abstractId]. */
    private fun XWPFDocument.bulletList(abstractId: String = "0") {
        val numbering = createNumbering()
        val abstract = CTAbstractNum.Factory.newInstance()
        abstract.abstractNumId = BigInteger.ZERO
        abstract.addNewLvl().apply {
            ilvl = BigInteger.ZERO
            addNewNumFmt().`val` = STNumberFormat.BULLET
        }
        numbering.addNum(numbering.addAbstractNum(XWPFAbstractNum(abstract)))
        if (abstractId != "0") {
            val list = numbering.nums.single().ctNum.abstractNumId.domNode as org.w3c.dom.Element
            list.setAttributeNS("http://schemas.openxmlformats.org/wordprocessingml/2006/main", "w:val", abstractId)
        }
    }

    private fun listed(level: String?) = withProperties(
        "<w:numPr>" + (level?.let { "<w:ilvl w:val=\"$it\"/>" } ?: "") + "<w:numId w:val=\"1\"/></w:numPr>",
    )

    @Test
    fun bulletList_isReadAsBullets_withOrWithoutALevel() {
        for (level in listOf("0", null, "")) {
            val paragraph = paragraphs(docx(listed(level)) { bulletList() }).single()
            assertEquals("level $level", WordDocument.ListType.BULLET, paragraph.props.listType)
        }
    }

    @Test
    fun listWhoseAbstractListIsNotANumber_opensAsNumbered() {
        val paragraph = paragraphs(docx(listed("0")) { bulletList(abstractId = "") }).single()
        assertEquals("p", paragraph.text)
        assertEquals(WordDocument.ListType.NUMBER, paragraph.props.listType)
    }

    @Test
    fun indentWithAUnit_isReadInTwips() {
        assertEquals(720, paragraphs(docx(withProperties("<w:ind w:left=\"0.5in\"/>"))).single().props.indentTwips)
        assertEquals(720, paragraphs(docx(withProperties("<w:ind w:start=\"1.27cm\"/>"))).single().props.indentTwips)
    }

    @Test
    fun indentAndAlignmentThatAreNotAllowed_stillOpen() {
        val bytes = docx(withProperties("<w:ind w:left=\"\"/><w:jc w:val=\"sideways\"/>"))
        val paragraph = paragraphs(bytes).single()
        assertEquals("p", paragraph.text)
        assertEquals(0, paragraph.props.indentTwips)
        assertEquals(WordDocument.Align.START, paragraph.props.align)
    }

    @Test
    fun applyEdits_canEditTableCellAndAddRow() {
        val bytes = tableDocx()
        val edited = WordDocument.applyEditsAndSerialize(
            bytes,
            tableEdits = mapOf(
                1 to WordDocument.TableEdit.of(listOf(listOf("Cell")))
                    .insertRow(1)
                    .setCell(0, 0, "Updated Cell")
                    .setCell(1, 0, "New Row Cell"),
            ),
        )
        val blocks = WordDocument.read(edited).blocks
        val table = blocks.filterIsInstance<WordDocument.TableBlock>().first()
        assertEquals(2, table.rows.size)
        assertEquals("Updated Cell", table.rows[0][0])
        assertEquals("New Row Cell", table.rows[1][0])
    }

    // ---- Saving keeps what the editor does not model ------------------------

    private fun entries(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                map[entry.name] = zip.readBytes()
            }
        }
        return map
    }

    /** A .docx whose body is exactly [body]. */
    private fun docx(body: String, base: XWPFDocument.() -> Unit = {}): ByteArray {
        val parts = entries(ByteArrayOutputStream().also { o -> XWPFDocument().use { it.base(); it.write(o) } }.toByteArray())
        parts["word/document.xml"] = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<w:body>$body</w:body></w:document>").toByteArray()
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                for ((name, data) in parts) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data)
                }
            }
        }.toByteArray()
    }

    private fun body(bytes: ByteArray): String =
        String(entries(bytes).getValue("word/document.xml")).substringAfter("<w:body>").substringBefore("</w:body>")

    private fun para(text: String) = "<w:p><w:r><w:t>$text</w:t></w:r></w:p>"

    private fun runs(bytes: ByteArray, block: Int = 0) = (WordDocument.read(bytes).blocks[block] as WordDocument.ParagraphBlock).runs

    private fun text(bytes: ByteArray, block: Int = 0) = (WordDocument.read(bytes).blocks[block] as WordDocument.ParagraphBlock).text

    /** [bytes] saved after the text of paragraph [block] becomes [newText], each character keeping its style. */
    private fun retype(bytes: ByteArray, newText: String, block: Int = 0): ByteArray {
        val styled = WordRichText.mergeEdit(WordRichText.toAnnotated(runs(bytes, block)), newText)
        return WordDocument.applyEditsAndSerialize(bytes, edits = mapOf(block to WordRichText.toRuns(styled)))
    }

    private val png = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
    )

    /** A paragraph holding [pictures] pictures and then "caption", then "second", "third" and a table. */
    private fun pictureDocx(pictures: Int): ByteArray = ByteArrayOutputStream().also { out ->
        XWPFDocument().use { doc ->
            val first = doc.createParagraph()
            repeat(pictures) {
                first.createRun().addPicture(ByteArrayInputStream(png), PictureType.PNG, "i$it.png", 9525, 9525)
            }
            first.createRun().setText("caption")
            doc.createParagraph().createRun().setText("second")
            doc.createParagraph().createRun().setText("third")
            doc.createTable().getRow(0).getCell(0).setText("Cell")
            doc.write(out)
        }
    }.toByteArray()

    private fun blockTexts(bytes: ByteArray) = WordDocument.read(bytes).blocks.mapNotNull {
        when (it) {
            is WordDocument.ParagraphBlock -> it.text
            is WordDocument.TableBlock -> it.rows.toString()
            else -> null
        }
    }

    private fun blockOf(bytes: ByteArray, text: String) =
        WordDocument.read(bytes).blocks.indexOfFirst { (it as? WordDocument.ParagraphBlock)?.text == text }

    private fun pictureCount(bytes: ByteArray) = WordDocument.read(bytes).blocks.count { it is WordDocument.ImageBlock }

    @Test
    fun edit_afterAParagraphWithAPictureAndText_savesToItsOwnParagraph() {
        for (pictures in 1..2) {
            val original = pictureDocx(pictures)
            val saved = retype(original, "SECOND EDITED", blockOf(original, "second"))
            assertEquals(listOf("caption", "SECOND EDITED", "third", "[[Cell]]"), blockTexts(saved))
            assertEquals(pictures, pictureCount(saved))
        }
    }

    @Test
    fun edit_ofATextBesideAPicture_keepsThePicture() {
        val original = pictureDocx(1)
        val saved = retype(original, "caption!", blockOf(original, "caption"))
        assertEquals(listOf("caption!", "second", "third", "[[Cell]]"), blockTexts(saved))
        assertEquals(1, pictureCount(saved))
    }

    @Test
    fun tableEdit_afterAParagraphWithAPicture_isSaved() {
        val original = pictureDocx(1)
        val table = WordDocument.read(original).blocks.indexOfFirst { it is WordDocument.TableBlock }
        val saved = WordDocument.applyEditsAndSerialize(
            original,
            tableEdits = mapOf(table to WordDocument.TableEdit.of(listOf(listOf("Cell"))).setCell(0, 0, "New")),
        )
        assertEquals("[[New]]", blockTexts(saved).last())
    }

    @Test
    fun edit_ofAnEmptyDocument_isSaved() {
        val original = docx("")
        val saved = WordDocument.applyEditsAndSerialize(original, edits = mapOf(0 to listOf(WordDocument.Run("typed"))))
        assertEquals("typed", text(saved))
    }

    private val rich = "<w:p><w:r><w:rPr><w:rStyle w:val=\"Em\"/><w:highlight w:val=\"yellow\"/>" +
        "<w:vertAlign w:val=\"superscript\"/></w:rPr><w:t>mark </w:t></w:r>" +
        "<w:hyperlink w:anchor=\"top\"><w:r><w:t>link</w:t></w:r></w:hyperlink>" +
        "<w:r><w:t xml:space=\"preserve\"> page </w:t></w:r>" +
        "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText> PAGE </w:instrText></w:r>" +
        "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>7</w:t></w:r>" +
        "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>" +
        "<w:r><w:footnoteReference w:id=\"1\"/></w:r><w:r><w:t xml:space=\"preserve\"> end</w:t></w:r></w:p>"

    private val richText = "mark link page 7\uFFFC end"

    private fun assertRichKept(saved: ByteArray) {
        val xml = body(saved)
        for (kept in listOf("rStyle", "highlight", "superscript", "w:anchor=\"top\"", "PAGE", "fldCharType=\"end\"", "footnoteReference")) {
            assertTrue("$kept in $xml", xml.contains(kept))
        }
        assertFalse(xml, xml.contains("footnoteRef:"))
    }

    @Test
    fun read_aFootnoteReferenceIsOneMarker() {
        assertEquals(richText, text(docx(rich)))
    }

    @Test
    fun edit_keepsWhatTheEditorDoesNotModel() {
        val saved = retype(docx(rich), "marked link page 7\uFFFC end.")
        assertEquals("marked link page 7\uFFFC end.", text(saved))
        assertRichKept(saved)
    }

    @Test
    fun save_ofUnchangedText_leavesTheParagraphAsItWas() {
        val original = docx(rich)
        val untouched = WordDocument.applyEditsAndSerialize(original)
        val saved = WordDocument.applyEditsAndSerialize(original, edits = mapOf(0 to runs(original)))
        assertEquals(body(untouched), body(saved))
    }

    @Test
    fun deletingTheFootnoteMarker_removesTheReference() {
        val saved = retype(docx(rich), "mark link page 7 end")
        assertEquals("mark link page 7 end", text(saved))
        assertFalse(body(saved).contains("footnoteReference"))
    }

    @Test
    fun typingAfterALink_staysOutsideIt_andReplacingInsideStaysInside() {
        val original = docx("<w:p><w:hyperlink w:anchor=\"top\"><w:r><w:t>link</w:t></w:r></w:hyperlink></w:p>")
        val after = body(retype(original, "link more"))
        assertTrue(after, after.substringAfter("</w:hyperlink>").contains(" more"))
        val inside = body(retype(original, "lint"))
        assertTrue(inside, inside.substringBefore("</w:hyperlink>").contains(">lint<"))
    }

    @Test
    fun formattingChange_touchesOnlyItsRangeAndKeepsTheRest() {
        val original = docx("<w:p><w:r><w:rPr><w:b/><w:bCs/><w:highlight w:val=\"yellow\"/></w:rPr><w:t>boldtext</w:t></w:r></w:p>")
        val value = TextFieldValue(WordRichText.toAnnotated(runs(original)), TextRange(0, 4))
        val unbolded = WordRichText.restyleSelection(value) { it.copy(bold = false) }
        val saved = WordDocument.applyEditsAndSerialize(original, edits = mapOf(0 to WordRichText.toRuns(unbolded.annotatedString)))
        val read = runs(saved)
        assertEquals(listOf("bold", "text"), read.map { it.text })
        assertEquals(listOf(false, true), read.map { it.style.bold })
        assertEquals(2, Regex("highlight").findAll(body(saved)).count())
    }

    @Test
    fun edit_keepsTrackedChangesCommentsAndContentControls() {
        val original = docx(
            "<w:p><w:commentRangeStart w:id=\"0\"/><w:r><w:t>one </w:t></w:r><w:commentRangeEnd w:id=\"0\"/>" +
                "<w:del w:id=\"1\" w:author=\"a\"><w:r><w:delText>gone</w:delText></w:r></w:del>" +
                "<w:sdt><w:sdtContent><w:r><w:t>boxed</w:t></w:r></w:sdtContent></w:sdt>" +
                "<w:r><w:t xml:space=\"preserve\"> two</w:t></w:r></w:p>",
        )
        val before = text(original)
        val saved = retype(original, "$before!")
        assertEquals("$before!", text(saved))
        val xml = body(saved)
        for (kept in listOf("commentRangeStart", "commentRangeEnd", "delText", "sdtContent")) assertTrue(xml, xml.contains(kept))
    }

    @Test
    fun typedNewlinesAndTabs_becomeBreaksAndTabs() {
        val saved = retype(docx(para("ab")), "a\n\tb")
        assertTrue(body(saved), body(saved).contains("<w:br/>") && body(saved).contains("<w:tab/>"))
        assertEquals("a\n\tb", text(saved))
    }

    @Test
    fun edit_besideAnEmoji_neverSplitsIt() {
        val saved = retype(docx(para("a\uD83D\uDE00b")), "a\uD83D\uDE01b")
        assertEquals("a\uD83D\uDE01b", text(saved))
    }

    private fun cell(inner: String, properties: String = "") = "<w:tc>$properties$inner</w:tc>"

    private fun shade(fill: String) = "<w:tcPr><w:shd w:val=\"clear\" w:fill=\"$fill\"/></w:tcPr>"

    /** Three rows of two cells; the first cell of each row is shaded with its own colour. */
    private fun shadedTable(): ByteArray {
        val rows = listOf("a" to "FF0000", "b" to "00FF00", "c" to "0000FF").joinToString("") { (name, fill) ->
            "<w:tr>" + cell("<w:p><w:pPr><w:bidi/></w:pPr><w:r><w:rPr><w:rtl/></w:rPr><w:t>${name}1</w:t></w:r></w:p>", shade(fill)) +
                cell(para("${name}2")) + "</w:tr>"
        }
        return docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol w:w=\"100\"/><w:gridCol w:w=\"200\"/></w:tblGrid>$rows</w:tbl>")
    }

    private fun table(bytes: ByteArray) = WordDocument.read(bytes).blocks[0] as WordDocument.TableBlock

    private fun saveTable(bytes: ByteArray, change: (WordDocument.TableEdit) -> WordDocument.TableEdit): ByteArray =
        WordDocument.applyEditsAndSerialize(bytes, tableEdits = mapOf(0 to change(WordDocument.TableEdit.of(table(bytes).rows))))

    /** The shading of the first cell and the texts of each saved row. */
    private fun rowsWithShading(bytes: ByteArray): List<String> =
        body(bytes).split("<w:tr>").drop(1).map { row ->
            (Regex("w:fill=\"([0-9A-F]+)\"").find(row)?.groupValues?.get(1) ?: "-") + " " +
                Regex("<w:t(?: [^>]*)?>([^<]*)</w:t>").findAll(row).joinToString(",") { it.groupValues[1] }
        }

    @Test
    fun tableEdit_leavesOtherCellsAsTheyWere() {
        val original = shadedTable()
        val untouched = body(WordDocument.applyEditsAndSerialize(original))
        val saved = body(saveTable(original) { it.setCell(1, 1, "changed") })
        assertEquals(untouched.replace(">b2<", ">changed<"), saved.replace(" xml:space=\"preserve\"", ""))
    }

    @Test
    fun cellWithTwoParagraphs_readsOnTwoLinesAndKeepsBoth() {
        val original = docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/><w:gridCol/></w:tblGrid><w:tr>${cell(para("one") + para("two"))}${cell(para("x"))}</w:tr></w:tbl>")
        assertEquals(listOf(listOf("one\ntwo", "x")), table(original).rows)
        val other = saveTable(original) { it.setCell(0, 1, "y") }
        assertEquals(listOf(listOf("one\ntwo", "y")), table(other).rows)
        val edited = saveTable(original) { it.setCell(0, 0, "one!\ntwo") }
        assertEquals(listOf(listOf("one!\ntwo", "x")), table(edited).rows)
        assertEquals(3, Regex("<w:p>").findAll(body(edited)).count())
    }

    @Test
    fun deletingAColumn_removesItsCellsAndItsGridColumn() {
        val saved = saveTable(shadedTable()) { it.deleteColumn(0) }
        assertEquals(listOf(listOf("a2"), listOf("b2"), listOf("c2")), table(saved).rows)
        assertTrue(body(saved), body(saved).contains("<w:tblGrid><w:gridCol w:w=\"200\"/></w:tblGrid>"))
    }

    @Test
    fun deletingAMiddleRow_takesItsFormattingWithIt() {
        val saved = saveTable(shadedTable()) { it.deleteRow(1) }
        assertEquals(listOf("FF0000 a1,a2", "0000FF c1,c2"), rowsWithShading(saved))
    }

    @Test
    fun insertingARow_keepsOthersAndCopiesItsNeighboursFormatting() {
        val saved = saveTable(shadedTable()) { it.insertRow(1).setCell(1, 0, "new") }
        assertEquals(listOf("FF0000 a1,a2", "FF0000 new", "00FF00 b1,b2", "0000FF c1,c2"), rowsWithShading(saved))
        val added = body(saved).split("<w:tr>")[2]
        assertTrue("direction copied: $added", added.contains("<w:bidi/>") && added.contains("<w:rtl/>"))
    }

    @Test
    fun insertingAColumn_addsItsGridColumnAndCopiesItsNeighbour() {
        val saved = saveTable(shadedTable()) { it.insertColumn(1) }
        assertEquals(listOf("a1", "", "a2"), table(saved).rows[0])
        assertEquals(3, Regex("<w:gridCol").findAll(body(saved)).count())
        assertEquals(6, Regex("w:fill=").findAll(body(saved)).count())
    }

    /** Three grid columns: a cell over two of them, then a row of three. */
    private fun wideCellTable(firstRowProperties: String = ""): ByteArray {
        val wide = cell(para("wide"), "<w:tcPr><w:gridSpan w:val=\"2\"/></w:tcPr>")
        val grid = "<w:tblGrid><w:gridCol/><w:gridCol/><w:gridCol/></w:tblGrid>"
        return docx(
            "<w:tbl><w:tblPr/>$grid<w:tr>$firstRowProperties$wide${cell(para("total"))}</w:tr>" +
                "<w:tr>${cell(para("a"))}${cell(para("b"))}${cell(para("c"))}</w:tr></w:tbl>",
        )
    }

    private fun layout(block: WordDocument.TableBlock, edit: WordDocument.TableEdit) =
        edit.rows.indices.map { r -> edit.rows[r].indices.map { c -> block.columnOf(edit, r, c) to block.spanOf(edit, r, c) } }

    @Test
    fun mergedCell_coversItsGridColumns() {
        val block = table(wideCellTable())
        val edit = WordDocument.TableEdit.of(block.rows)
        assertEquals(listOf(listOf(0 to 2, 2 to 1), listOf(0 to 1, 1 to 1, 2 to 1)), layout(block, edit))
        assertEquals(3, block.columnCount(edit))
    }

    @Test
    fun addedRow_isLaidOutLikeTheRowItCopies() {
        val block = table(wideCellTable())
        val edit = WordDocument.TableEdit.of(block.rows).insertRow(1)
        assertEquals(listOf(0 to 2, 2 to 1), layout(block, edit)[1])
    }

    @Test
    fun rowThatStartsLate_keepsItsColumns() {
        val skipped = "<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/><w:gridCol/></w:tblGrid>" +
            "<w:tr><w:trPr><w:gridBefore w:val=\"1\"/></w:trPr>${cell(para("late"))}</w:tr>" +
            "<w:tr>${cell(para("a"))}${cell(para("b"))}</w:tr></w:tbl>"
        val block = table(docx(skipped))
        val edit = WordDocument.TableEdit.of(block.rows)
        assertEquals(listOf(listOf(1 to 1), listOf(0 to 1, 1 to 1)), layout(block, edit))
        assertEquals(2, block.columnCount(edit))
    }

    @Test
    fun noteReference_isDrawnAsARaisedMarkInItsPlace() {
        val text = buildAnnotatedString {
            append("note\uFFFC ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("bold") }
        }
        val drawn = WordRichText.showNoteMarks(text, Color.Red)
        assertEquals("note\u2020 bold", drawn.text)
        val mark = drawn.spanStyles.single { it.start == 4 && it.end == 5 }.item
        assertEquals(Color.Red to BaselineShift(0.3f), mark.color to mark.baselineShift)
        assertEquals(0.9.em, mark.fontSize)
        assertTrue(drawn.spanStyles.containsAll(text.spanStyles))
    }

    @Test
    fun mergedCells_lockTheStructureTheyTie() {
        val spanned = docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/><w:gridCol/></w:tblGrid><w:tr>${cell(para("wide"), "<w:tcPr><w:gridSpan w:val=\"2\"/></w:tcPr>")}</w:tr></w:tbl>")
        assertEquals(false to true, table(spanned).let { it.rowsLocked to it.columnsLocked })
        val merged = docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/></w:tblGrid><w:tr>${cell(para("top"), "<w:tcPr><w:vMerge w:val=\"restart\"/></w:tcPr>")}</w:tr><w:tr>${cell("<w:p/>", "<w:tcPr><w:vMerge/></w:tcPr>")}</w:tr></w:tbl>")
        assertEquals(true to true, table(merged).let { it.rowsLocked to it.columnsLocked })
        assertEquals(false to false, table(shadedTable()).let { it.rowsLocked to it.columnsLocked })
    }

    @Test
    fun rightToLeftRun_readsAndWritesItsComplexScriptForms() {
        val original = docx("<w:p><w:r><w:rPr><w:bCs/><w:sz w:val=\"28\"/><w:szCs w:val=\"36\"/><w:rtl/></w:rPr><w:t>abc</w:t></w:r></w:p>")
        val style = runs(original).single().style
        assertEquals(true to 18f, style.bold to style.sizePt)
        val resized = WordDocument.applyEditsAndSerialize(
            original,
            edits = mapOf(0 to listOf(WordDocument.Run("abc", style.copy(bold = false, sizePt = 20f)))),
        )
        val xml = body(resized)
        for (written in listOf("<w:b w:val=\"0\"/>", "<w:bCs w:val=\"0\"/>", "<w:sz w:val=\"40\"/>", "<w:szCs w:val=\"40\"/>", "<w:rtl/>")) {
            assertTrue("$written in $xml", xml.contains(written))
        }
    }

    @Test
    fun typingIntoACellWithNoParagraphOfItsOwn_addsOne() {
        val boxed = "<w:sdt><w:sdtContent>${para("boxed")}</w:sdtContent></w:sdt>"
        val original = docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/></w:tblGrid><w:tr>${cell(boxed)}</w:tr></w:tbl>")
        val saved = saveTable(original) { it.setCell(0, 0, "typed") }
        assertEquals(listOf(listOf("typed")), table(saved).rows)
        assertTrue(body(saved), body(saved).contains("boxed"))
    }

    // ---- The saved file stays a valid Word document -------------------------

    private val change = "w:id=\"9\" w:author=\"a\""

    @Test
    fun aNewRunProperty_goesBeforeTheElementsThatMustStayLast() {
        for (last in listOf("<w:rPrChange $change><w:rPr/></w:rPrChange>", "<w14:glow xmlns:w14=\"http://schemas.microsoft.com/office/word/2010/wordml\"/>")) {
            val original = docx("<w:p><w:r><w:rPr><w:b/>$last</w:rPr><w:t>abc</w:t></w:r></w:p>")
            val style = runs(original).single().style
            val saved = body(
                WordDocument.applyEditsAndSerialize(original, edits = mapOf(0 to listOf(WordDocument.Run("abc", style.copy(sizePt = 20f))))),
            )
            val name = last.substringAfter('<').substringBefore(' ').substringAfter(':')
            assertTrue(saved, saved.indexOf("<w:sz ") in 0 until saved.indexOf(name))
        }
    }

    /** The direct children of the saved table, by name, with the text of each row. */
    private fun tableChildren(bytes: ByteArray): List<String> = XWPFDocument(ByteArrayInputStream(bytes)).use { doc ->
        val table = doc.tables.single().ctTbl.domNode
        WordXml.elements(table).filterNot { it.localName == "tblGrid" || it.localName == "tblPr" }.map { child ->
            val text = child.getElementsByTagNameNS("*", "t")
            child.localName + (0 until text.length).joinToString("") { text.item(it).firstChild?.nodeValue.orEmpty() }
        }
    }

    @Test
    fun rowChanges_leaveWhatSitsBetweenTheRowsInPlace() {
        fun row(text: String) = "<w:tr>${cell(para(text))}</w:tr>"
        val original = docx(
            "<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/></w:tblGrid>${row("a")}<w:bookmarkEnd w:id=\"0\"/>" +
                "<w:sdt><w:sdtContent>${row("boxed")}</w:sdtContent></w:sdt>${row("c")}</w:tbl>",
        )
        val inserted = saveTable(original) { it.insertRow(1).setCell(1, 0, "new") }
        assertEquals(listOf("tra", "trnew", "bookmarkEnd", "sdtboxed", "trc"), tableChildren(inserted))
        val deleted = saveTable(original) { it.deleteRow(0) }
        assertEquals(listOf("bookmarkEnd", "sdtboxed", "trc"), tableChildren(deleted))
        val first = saveTable(original) { it.insertRow(0).setCell(0, 0, "top") }
        assertEquals(listOf("trtop", "tra", "bookmarkEnd", "sdtboxed", "trc"), tableChildren(first))
    }

    @Test
    fun addedRows_carryNoRangeMarkerOfTheirNeighbour() {
        // Every marker that opens or closes a range by id: between the cells and inside one.
        val between = "<w:bookmarkStart w:id=\"1\" w:name=\"a\"/><w:commentRangeStart w:id=\"2\"/><w:permStart w:id=\"3\"/>"
        val closing = "<w:bookmarkEnd w:id=\"1\"/><w:commentRangeEnd w:id=\"2\"/><w:permEnd w:id=\"3\"/>"
        val inside = "<w:moveFromRangeStart w:id=\"4\" w:author=\"a\" w:name=\"m\"/>${para("x")}<w:moveFromRangeEnd w:id=\"4\"/>" +
            "<w:customXmlInsRangeStart w:id=\"5\" w:author=\"a\"/><w:customXmlInsRangeEnd w:id=\"5\"/>"
        val row = "<w:tr>$between${cell(inside)}$closing${cell(para("y"))}</w:tr>"
        val original = docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/><w:gridCol/></w:tblGrid>$row</w:tbl>")
        val markers = Regex("<w:[A-Za-z]*(?:bookmark|Range|perm)[A-Za-z]* [^>]*>")
        fun found(bytes: ByteArray) = markers.findAll(body(bytes)).map { it.value }.toList()
        val before = found(original)
        assertEquals(10, before.size)
        for (at in 0..1) {
            val saved = saveTable(original) { it.insertRow(at).setCell(at, 0, "new") }
            assertEquals(body(saved), before, found(saved))
            assertEquals(2, table(saved).rows.size)
        }
    }

    @Test
    fun addedRowsAndCells_carryNoTrackedChangeOfTheirNeighbour() {
        val row = "<w:tr><w:trPr><w:del $change/></w:trPr><w:tc><w:tcPr><w:cellDel $change/></w:tcPr>" +
            "<w:p><w:pPr><w:rPr><w:del $change/></w:rPr><w:pPrChange $change><w:pPr/></w:pPrChange></w:pPr>" +
            "<w:r><w:rPr><w:b/><w:rPrChange $change><w:rPr/></w:rPrChange></w:rPr><w:t>old</w:t></w:r></w:p></w:tc></w:tr>"
        val original = docx("<w:tbl><w:tblPr/><w:tblGrid><w:gridCol/></w:tblGrid>$row</w:tbl>")
        val marks = Regex("<w:(del|cellDel|pPrChange|rPrChange)[ />]")
        fun count(xml: String) = marks.findAll(xml).count()
        val before = count(body(original))
        for (edit in listOf<(WordDocument.TableEdit) -> WordDocument.TableEdit>({ it.insertRow(1) }, { it.insertColumn(1) })) {
            val saved = body(saveTable(original, edit))
            assertEquals(saved, before, count(saved))
            assertTrue("formatting still copied", Regex("<w:b/>").findAll(saved).count() == 2)
        }
    }
}

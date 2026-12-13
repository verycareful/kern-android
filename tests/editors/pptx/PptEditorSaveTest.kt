package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import java.io.File
import org.apache.poi.openxml4j.opc.TargetMode
import org.apache.poi.sl.usermodel.Placeholder
import org.apache.poi.sl.usermodel.ShapeType
import org.apache.poi.xslf.usermodel.SlideLayout
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFRelation
import org.apache.poi.xslf.usermodel.XSLFSlide
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.xmlbeans.XmlOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextParagraph
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What a save leaves in the file: open a deck, edit it the way the text field and the
 * toolbar do, save, and look at the XML. Only what was edited may differ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PptEditorSaveTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        dir = File("build/tmp/ppt-editor-save-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    // Fixtures and helpers

    private fun paragraph(xml: String): CTTextParagraph = CTTextParagraph.Factory.parse(
        """<a:p xmlns:a="$A" xmlns:r="$R" xmlns:mc="$MC">$xml</a:p>""",
        XmlOptions().setLoadReplaceDocumentElement(null),
    )

    private fun XSLFSlide.box(vararg paragraphs: String): XSLFTextShape = createTextBox().also { box ->
        box.setText("x")
        (box.xmlObject as CTShape).txBody.setPArray(paragraphs.map { paragraph(it) }.toTypedArray())
    }

    private fun XSLFSlide.link(url: String): String =
        packagePart.addExternalRelationship(url, XSLFRelation.HYPERLINK.relation).id

    private fun deck(build: XMLSlideShow.() -> Unit): ByteArray =
        PptFixtures.bytesOf(PptFixtures.themed().apply(build))

    /** A deck of one slide with one text box holding [paragraphs]. `LINK` is a link's relationship id. */
    private fun boxDeck(vararg paragraphs: String): ByteArray = deck {
        val slide = createSlide()
        val id = slide.link("https://example.com/")
        slide.box(*paragraphs.map { it.replace("LINK", id) }.toTypedArray())
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MS)
        }
    }

    private fun open(bytes: ByteArray): PptEditorViewModel {
        val file = File(dir, "deck.pptx").apply { writeBytes(bytes) }
        val vm = PptEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(file.absoluteFile).toString())
        waitFor { !vm.loading }
        assertNull(vm.error)
        return vm
    }

    @Test
    fun aFileThatFailsToOpen_keepsItsName() {
        val file = File(dir, "broken.pptx").apply { writeBytes("not a document".toByteArray()) }
        val vm = PptEditorViewModel(RuntimeEnvironment.getApplication())
        vm.start(Uri.fromFile(file.absoluteFile).toString())
        waitFor { !vm.loading }
        assertNotNull(vm.error)
        assertEquals("broken.pptx", vm.fileName)
    }

    private fun save(vm: PptEditorViewModel): ByteArray {
        var ok: Boolean? = null
        vm.save { success, _ -> ok = success }
        waitFor { ok != null }
        assertEquals(true, ok)
        return File(dir, "deck.pptx").readBytes()
    }

    private fun PptEditorViewModel.text(shape: Int = 0) = currentShapes[shape].textValue.text

    /** The text field's report of an edit: plain text. */
    private fun PptEditorViewModel.type(text: String, shape: Int = 0) =
        updateShapeValue(shape, TextFieldValue(text, TextRange(text.length)))

    private fun PptEditorViewModel.select(start: Int, end: Int, shape: Int = 0) {
        selectShape(shape)
        updateShapeValue(shape, TextFieldValue(text(shape), TextRange(start, end)))
    }

    private fun edited(bytes: ByteArray, edit: PptEditorViewModel.() -> Unit): ByteArray = save(open(bytes).apply(edit))

    private fun <T> slides(bytes: ByteArray, look: (List<XSLFSlide>) -> T): T =
        PptFixtures.reopen(bytes).use { look(it.slides) }

    private fun paragraphs(bytes: ByteArray, slide: Int = 0, shape: Int = 0): List<CTTextParagraph> = slides(bytes) { all ->
        (all[slide].shapes.filterIsInstance<XSLFTextShape>()[shape].xmlObject as CTShape).txBody.pList
            .map { it.copy() as CTTextParagraph }
    }

    /** A paragraph's children in short: `text`, `[text](link)`, `<br>`, `{type:text}` and other elements by name. */
    private fun outline(p: CTTextParagraph): String = buildString {
        var node = p.domNode.firstChild
        // A copied fragment's DOM node is the fragment, with the paragraph's children under it.
        while (node != null) {
            val children = generateSequence(node.firstChild) { it.nextSibling }.toList()
            val text = children.filter { it.localName == "t" }.joinToString("") { it.firstChild?.nodeValue.orEmpty() }
            val linked = children.filter { it.localName == "rPr" }
                .any { rPr -> generateSequence(rPr.firstChild) { it.nextSibling }.any { it.localName == "hlinkClick" } }
            when (node.localName) {
                "r" -> append(if (linked) "[$text]" else text)
                "br" -> append("<br>")
                "fld" -> append("{$text}")
                "pPr", "endParaRPr", null -> Unit
                else -> append("<${node.localName}>")
            }
            node = node.nextSibling
        }
    }

    private fun outlines(bytes: ByteArray, slide: Int = 0, shape: Int = 0) = paragraphs(bytes, slide, shape).map { outline(it) }

    private val mixed = arrayOf(
        """<a:r><a:rPr lang="fr-FR"/><a:t>see </a:t></a:r>""" +
            """<a:r><a:rPr lang="de-DE"><a:hlinkClick r:id="LINK"/></a:rPr><a:t>link</a:t></a:r>""" +
            """<a:br><a:rPr lang="en-GB"/></a:br>""" +
            """<a:r><a:rPr strike="sngStrike"/><a:t>page </a:t></a:r>""" +
            """<a:fld id="{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}" type="slidenum"><a:rPr lang="en-US"/><a:t>7</a:t></a:fld>""",
        """<a:pPr algn="r"/><a:r><a:rPr spc="300"/><a:t>last</a:t></a:r>""",
    )

    // Links, line breaks and fields

    @Test
    fun anEditElsewhereInTheBox_keepsLinkBreakAndField() {
        val before = boxDeck(*mixed)
        val out = edited(before) { type(text().replace("last", "final")) }
        assertEquals(listOf("see [link]<br>page {7}", "final"), outlines(out))
        assertEquals(paragraphs(before)[0].xmlText(), paragraphs(out)[0].xmlText())
        assertEquals(300, (paragraphs(out)[1].getRArray(0).rPr.spc as Number).toInt())
        assertTrue(slides(out) { it[0].packagePart.relationships.any { rel -> rel.targetURI.toString() == "https://example.com/" } })
    }

    @Test
    fun anEditBesideThem_keepsLinkBreakAndField() {
        val out = edited(boxDeck(*mixed)) { type(text().replace("see ", "SEE ")); type(text().replace("page ", "pages ")) }
        assertEquals(listOf("SEE [link]<br>pages {7}", "last"), outlines(out))
    }

    @Test
    fun typingInsideALink_staysInTheLink() {
        assertEquals("see [liXnk]<br>page {7}", outlines(edited(boxDeck(*mixed)) { type(text().replace("link", "liXnk")) })[0])
    }

    @Test
    fun typingRightAfterALink_isNotPartOfIt() {
        assertEquals("see [link]s<br>page {7}", outlines(edited(boxDeck(*mixed)) { type(text().replace("link", "links")) })[0])
    }

    @Test
    fun typingBeforeALinkThatStartsTheText_isNotPartOfIt() {
        val bytes = boxDeck("""<a:r><a:rPr b="1"><a:hlinkClick r:id="LINK"/></a:rPr><a:t>link</a:t></a:r>""")
        assertEquals(listOf("a [link]"), outlines(edited(bytes) { type("a link") }))
    }

    @Test
    fun typingRightAfterAField_keepsTheField() {
        assertEquals("see [link]<br>page {7} of 9", outlines(edited(boxDeck(*mixed)) { type(text().replace("7", "7 of 9")) })[0])
    }

    @Test
    fun changingTheTextOfAField_makesItPlainText() {
        // PowerPoint recomputes a field, so text typed into one would be thrown away there.
        val date = """<a:fld id="{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}" type="datetime1"><a:rPr lang="en-US" i="1"/><a:t>1/2/2020</a:t></a:fld>"""
        val out = edited(boxDeck(date)) { type("1/3/2020") }
        assertEquals(listOf("1/3/2020"), outlines(out))
        assertTrue(paragraphs(out)[0].rList.all { it.rPr.i && it.rPr.lang == "en-US" })
    }

    @Test
    fun deletingAField_removesIt() {
        assertEquals("see [link]<br>page ", outlines(edited(boxDeck(*mixed)) { type(text().replace("7", "")) })[0])
    }

    @Test
    fun restylingPartOfAField_keepsTheField() {
        val date = """<a:fld id="{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}" type="datetime1"><a:rPr lang="en-US"/><a:t>1/2/2020</a:t></a:fld>"""
        val out = edited(boxDeck(date)) { select(4, 8); toggleBold() }
        assertEquals(listOf("{1/2/2020}"), outlines(out))
        assertTrue(paragraphs(out)[0].getFldArray(0).rPr.b)
    }

    @Test
    fun deletingALineBreak_joinsTheLines() {
        assertEquals("see [link]page {7}", outlines(edited(boxDeck(*mixed)) { type(text().replace("link\n", "link")) })[0])
    }

    @Test
    fun aFormulaStaysWhereItIs() {
        val bytes = boxDeck(
            """<a:r><a:t>x </a:t></a:r><mc:AlternateContent><mc:Fallback><a:r><a:t>E</a:t></a:r></mc:Fallback></mc:AlternateContent><a:r><a:t> y</a:t></a:r>""",
        )
        assertEquals(listOf("x <AlternateContent> yz"), outlines(edited(bytes) { type(text() + "z") }))
    }

    // Alignment

    @Test
    fun aLineBreak_doesNotMoveTheAlignmentOfLaterParagraphs() {
        val vm = open(boxDeck("""<a:pPr algn="ctr"/><a:r><a:t>a</a:t></a:r><a:br/><a:r><a:t>b</a:t></a:r>""", """<a:pPr algn="r"/><a:r><a:t>c</a:t></a:r>"""))
        assertEquals("a\nb\nc", vm.text())
        val styles = vm.currentShapes[0].textValue.annotatedString.paragraphStyles
        assertEquals(TextAlign.Center, styles.single { 2 in it.start until it.end }.item.textAlign)
        assertEquals(TextAlign.Right, styles.single { 4 in it.start until it.end }.item.textAlign)
        vm.type("a\nb\ncd")
        assertEquals(listOf("ctr", "r"), paragraphs(save(vm)).map { it.pPr.algn.toString() })
    }

    @Test
    fun aligningOneLineOfABrokenParagraph_alignsTheParagraph() {
        val vm = open(boxDeck("""<a:r><a:t>a</a:t></a:r><a:br/><a:r><a:t>b</a:t></a:r>""", """<a:r><a:t>c</a:t></a:r>"""))
        vm.select(3, 3)
        vm.setAlignment(TextAlign.Center)
        val styles = vm.currentShapes[0].textValue.annotatedString.paragraphStyles
        assertEquals(TextAlign.Center, styles.single { 0 in it.start until it.end }.item.textAlign)
        val out = paragraphs(save(vm))
        assertEquals("ctr", out[0].pPr.algn.toString())
        assertFalse("the other paragraph still inherits", out[1].pPr?.isSetAlgn ?: false)
    }

    @Test
    fun typing_doesNotWriteTheInheritedAlignment() {
        val out = edited(boxDeck("""<a:r><a:t>a</a:t></a:r>""")) { type("ab") }
        assertFalse(paragraphs(out)[0].pPr?.isSetAlgn ?: false)
    }

    // Formatting

    @Test
    fun eachRunKeepsItsOwnFormatting() {
        val bytes = boxDeck(
            """<a:r><a:rPr lang="fr-FR" baseline="30000" b="1"><a:solidFill><a:schemeClr val="accent1"/></a:solidFill></a:rPr><a:t>one</a:t></a:r>""" +
                """<a:r><a:rPr lang="ta-IN" cap="small"><a:highlight><a:srgbClr val="FFFF00"/></a:highlight><a:latin typeface="+mj-lt"/></a:rPr><a:t>two</a:t></a:r>""",
        )
        val before = paragraphs(bytes)[0]
        val after = paragraphs(edited(bytes) { type("one!two"); type("one!two?") })[0]
        assertEquals("one!two?", outline(after))
        assertEquals(2, after.sizeOfRArray())
        for (i in 0..1) assertEquals(before.getRArray(i).rPr.xmlText(), after.getRArray(i).rPr.xmlText())
    }

    @Test
    fun aToolbarCommand_changesOnlyItsPropertyOnItsText() {
        val bytes = boxDeck("""<a:r><a:rPr lang="fr-FR" u="dbl"><a:solidFill><a:schemeClr val="accent1"/></a:solidFill></a:rPr><a:t>one two</a:t></a:r>""")
        val runs = paragraphs(edited(bytes) { select(4, 7); toggleBold() })[0].rList
        assertEquals(listOf("one ", "two"), runs.map { it.t })
        assertFalse(runs[0].rPr.isSetB)
        assertTrue(runs[1].rPr.b)
        for (run in runs) {
            assertEquals("fr-FR", run.rPr.lang)
            assertEquals("dbl", run.rPr.u.toString())
            assertTrue("the theme colour is not pinned", run.rPr.solidFill.isSetSchemeClr)
        }
    }

    @Test
    fun aColour_replacesAnyOtherFill() {
        val bytes = boxDeck("""<a:r><a:rPr><a:ln w="9525"/><a:noFill/><a:latin typeface="Arial"/></a:rPr><a:t>one</a:t></a:r>""")
        val rPr = paragraphs(edited(bytes) { select(0, 3); setColor("#FF0000") })[0].getRArray(0).rPr
        assertFalse(rPr.isSetNoFill)
        assertEquals("FF0000", rPr.solidFill.srgbClr.`val`.joinToString("") { "%02X".format(it) })
        assertTrue(rPr.validate())
    }

    @Test
    fun aTransparentColour_staysTransparent() {
        val bytes = boxDeck("""<a:r><a:rPr><a:solidFill><a:srgbClr val="112233"><a:alpha val="50000"/></a:srgbClr></a:solidFill></a:rPr><a:t>one</a:t></a:r>""")
        val fill = paragraphs(edited(bytes) { type("one two") })[0].getRArray(0).rPr.solidFill
        assertEquals(1, fill.srgbClr.sizeOfAlphaArray())
    }

    @Test
    fun textShrunkToFitItsBox_keepsItsSize() {
        val bytes = deck {
            val box = createSlide().box("""<a:r><a:rPr sz="4000"/><a:t>one two</a:t></a:r>""")
            val body = (box.xmlObject as CTShape).txBody.bodyPr
            if (body.isSetSpAutoFit) body.unsetSpAutoFit()
            body.addNewNormAutofit().fontScale = 50000
        }
        assertEquals(listOf(4000), paragraphs(edited(bytes) { type("one two!") })[0].rList.map { it.rPr.sz })
        // The editor shows and sets the size on screen, which the file scales down by half.
        val sized = paragraphs(edited(bytes) { select(0, 3); setFontSize(30f) })[0].rList
        assertEquals(listOf(6000, 4000), sized.map { it.rPr.sz })
    }

    // Paragraphs

    private val levels = arrayOf(
        """<a:pPr lvl="0"/><a:r><a:t>Ta</a:t></a:r><a:endParaRPr lang="de-DE"/>""",
        """<a:pPr lvl="1"/><a:r><a:t>Tb</a:t></a:r>""",
        """<a:pPr lvl="2"/><a:r><a:t>Tc</a:t></a:r>""",
    )

    private fun levelsOf(bytes: ByteArray) = paragraphs(bytes).map { it.pPr.lvl to outline(it) }

    @Test
    fun enter_splitsTheParagraphAndBothHalvesKeepItsProperties() {
        val out = edited(boxDeck(*levels)) { type("Ta\nT\nb\nTc") }
        assertEquals(listOf(0 to "Ta", 1 to "T", 1 to "b", 2 to "Tc"), levelsOf(out))
    }

    @Test
    fun deletingAParagraph_leavesTheOthersTheirProperties() {
        assertEquals(listOf(0 to "Ta", 2 to "Tc"), levelsOf(edited(boxDeck(*levels)) { type("Ta\nTc") }))
        assertEquals(listOf(1 to "Tb", 2 to "Tc"), levelsOf(edited(boxDeck(*levels)) { type("Tb\nTc") }))
        assertEquals(listOf(0 to "Ta", 1 to "Tb"), levelsOf(edited(boxDeck(*levels)) { type("Ta\nTb") }))
    }

    @Test
    fun joiningTwoParagraphs_keepsTheFirstOnesProperties() {
        assertEquals(listOf(0 to "TaTb", 2 to "Tc"), levelsOf(edited(boxDeck(*levels)) { type("TaTb\nTc") }))
    }

    @Test
    fun clearingTheText_leavesOneEmptyParagraph() {
        val out = edited(boxDeck(*levels)) { type("") }
        assertEquals(listOf(""), outlines(out))
    }

    @Test
    fun typingInAnEmptyParagraph_usesTheFormattingSavedThere() {
        val bytes = boxDeck("""<a:r><a:rPr sz="1200"/><a:t>a</a:t></a:r>""", """<a:endParaRPr lang="ta-IN" sz="3200" b="1"/>""")
        val vm = open(bytes)
        vm.type("a\nb")
        val rPr = paragraphs(save(vm))[1].getRArray(0).rPr
        assertEquals(3200, rPr.sz)
        assertTrue(rPr.b)
        assertEquals("ta-IN", rPr.lang)
        val style = PptRichText.toRuns(vm.currentShapes[0].textValue.annotatedString).last().style
        assertEquals(32f, style.sizePt)
        assertTrue(style.bold)
    }

    private fun titleDeck(text: String): ByteArray = deck {
        val layout = slideMasters[0].getLayout(SlideLayout.TITLE_ONLY)
        slideMasters[0].xmlObject.txStyles.titleStyle.lvl1PPr.defRPr.b = true
        createSlide(layout).placeholders.first { it.placeholder == Placeholder.TITLE }.setText(text)
    }

    @Test
    fun typingInAnEmptyPlaceholder_inheritsItsFormatting() {
        val bytes = deck {
            val layout = slideMasters[0].getLayout(SlideLayout.TITLE_ONLY)
            slideMasters[0].xmlObject.txStyles.titleStyle.lvl1PPr.defRPr.b = true
            createSlide(layout).placeholders.first { it.placeholder == Placeholder.TITLE }.clearText()
        }
        val rPr = paragraphs(edited(bytes) { type("N"); type("New") })[0].getRArray(0).rPr
        assertFalse("bold comes from the master", rPr?.isSetB ?: false)
        assertFalse(rPr?.isSetSz ?: false)
    }

    @Test
    fun retypingAClearedTitle_keepsItsFormatting() {
        val rPr = paragraphs(edited(titleDeck("Old")) { type(""); type("N"); type("New") })[0].getRArray(0).rPr
        assertFalse("bold comes from the master", rPr?.isSetB ?: false)
    }

    // The right shape, the right slide

    @Test
    fun clearingAFilledShape_doesNotSendTheNextEditToAnotherShape() {
        val bytes = deck {
            val slide = createSlide()
            slide.createAutoShape().apply {
                shapeType = ShapeType.RECT
                PptFixtures.place(this, 0, 0, 100, 100)
                setText("filled")
                (xmlObject as CTShape).spPr.addNewSolidFill().addNewSrgbClr().`val` = PptFixtures.hexBytes("AA0000")
            }
            slide.box("<a:r><a:t>second</a:t></a:r>")
            slide.box("<a:r><a:t>third</a:t></a:r>")
        }
        val out = edited(bytes) {
            type("", 0)
            type("SECOND", 1)
            beginShapeDrag(2)
            moveShape(2, 30f, 0f)
        }
        assertEquals(listOf(""), outlines(out, shape = 0))
        assertEquals(listOf("SECOND"), outlines(out, shape = 1))
        assertEquals(listOf("third"), outlines(out, shape = 2))
        val moved = slides(out) { all -> all[0].shapes.map { ((it.xmlObject as CTShape).spPr.xfrm?.off?.x as? Number)?.toLong() ?: 0L } }
        assertEquals("only the third shape was moved", listOf(0L, 0L), moved.take(2))
        assertTrue(moved[2] > 0L)
    }

    private fun pictureOnlyDeck() = deck { PptFixtures.addPicture(this, createSlide()) }

    @Test
    fun aSlideWithNoTextBox_showsNone_andATextBoxAddedThereIsSaved() {
        val vm = open(pictureOnlyDeck())
        assertEquals("a box the file does not have could be typed into and never saved", 0, vm.currentShapes.size)
        vm.addTextBox()
        vm.type("Caption")
        assertEquals(listOf(listOf("Caption")), PptFixtures.texts(save(vm)))
    }

    @Test
    fun aDeckWithNoSlides_savesTheSlideShown() {
        val vm = open(deck { })
        assertEquals(1, vm.slideCount)
        vm.addTextBox()
        vm.type("First")
        assertEquals(listOf(listOf("First")), PptFixtures.texts(save(vm)))
    }

    @Test
    fun writingBackWhatWasRead_changesNothing_inTheSampleDeck() {
        val bytes = File("sample-files/kern-sample.pptx").readBytes()
        val all = PptDocument.read(bytes).slideModels.flatMap { slide -> slide.shapes.map { (slide.slideIndex to it.shapeIndex) to it } }
        assertTrue(all.size > 5)
        val out = PptDocument.applyEditsAndSerialize(
            bytes,
            richEdits = all.associate { (key, shape) -> key to PptRichText.toRuns(PptRichText.toAnnotated(shape.runs)) },
            alignEdits = all.associate { (key, shape) -> key to shape.alignments },
        )
        fun xml(deck: ByteArray) = slides(deck) { list -> list.map { it.xmlObject.xmlText() } }
        assertEquals(xml(bytes), xml(out))
    }

    // Undo

    private fun abc() = PptFixtures.textDeck("A", "B", "C")

    @Test
    fun undoingADeletedSlide_savesTheSlide() {
        assertEquals(listOf(listOf("A"), listOf("B"), listOf("C")), PptFixtures.texts(edited(abc()) { deleteSlide(1); undo() }))
    }

    @Test
    fun undoingANewSlide_savesNoSlide_andLaterEditsLandRight() {
        val out = edited(abc()) {
            addSlide(PptDocument.PresetLayout.TITLE)
            undo()
            goToSlide(1)
            type("B!")
        }
        assertEquals(listOf(listOf("A"), listOf("B!"), listOf("C")), PptFixtures.texts(out))
    }

    @Test
    fun undoingAMoveADuplicateAndATextBox_savesNoneOfThem() {
        val out = edited(abc()) {
            moveSlide(0, 2)
            duplicateSlide(0)
            addTextBox()
            repeat(3) { undo() }
        }
        assertEquals(listOf(listOf("A"), listOf("B"), listOf("C")), PptFixtures.texts(out))
    }

    @Test
    fun redo_bringsTheSlideChangeBackToTheFile() {
        assertEquals(listOf(listOf("A"), listOf("C")), PptFixtures.texts(edited(abc()) { deleteSlide(1); undo(); redo() }))
    }

    @Test
    fun undoingAnEdit_leavesTheShapeAsItWas() {
        val bytes = boxDeck(*mixed)
        val out = edited(bytes) { type("gone"); undo() }
        assertEquals(paragraphs(bytes).map { it.xmlText() }, paragraphs(out).map { it.xmlText() })
    }

    // Duplicates

    @Test
    fun aDuplicate_keepsItsPictureAndLink_whateverIdsTheSourceUses() {
        val bytes = deck {
            val slide = createSlide()
            val image = addPicture(PptFixtures.png(), org.apache.poi.sl.usermodel.PictureData.PictureType.PNG)
            // The source names its picture and link with ids a new slide gives its layout.
            val part = slide.packagePart
            val layout = part.relationships.first()
            part.removeRelationship(layout.id)
            part.addRelationship(image.packagePart.partName, TargetMode.INTERNAL, XSLFRelation.IMAGE_PNG.relation, "rId1")
            part.addRelationship(layout.targetURI, TargetMode.INTERNAL, layout.relationshipType, "rId9")
            val link = slide.link("https://example.com/")
            slide.box("""<a:r><a:rPr><a:hlinkClick r:id="$link"/></a:rPr><a:t>link</a:t></a:r>""")
            slide.createAutoShape().apply {
                shapeType = ShapeType.RECT
                PptFixtures.place(this, 0, 0, 100, 100)
                (xmlObject as CTShape).spPr.addNewBlipFill().apply { addNewBlip().embed = "rId1"; addNewStretch().addNewFillRect() }
            }
        }
        val out = edited(bytes) { duplicateSlide(0) }
        val parsed = PptDocument.read(out)
        assertEquals(2, parsed.slideModels.size)
        for (slide in parsed.slideModels) {
            assertEquals(1, slide.decorations.filterIsInstance<PptDocument.PictureDecoration>().size)
        }
        slides(out) { all ->
            val id = (all[1].shapes.filterIsInstance<XSLFTextShape>()[0].xmlObject as CTShape).txBody.getPArray(0).getRArray(0).rPr.hlinkClick.id
            assertEquals("https://example.com/", all[1].packagePart.getRelationship(id).targetURI.toString())
            assertNotNull(all[1].slideLayout)
        }
    }

    @Test
    fun aDuplicate_hasItsOwnCopyOfTheSpeakerNotes() {
        val bytes = deck {
            val slide = createSlide()
            slide.box("<a:r><a:t>a</a:t></a:r>")
            getNotesSlide(slide).placeholders.first { it.placeholder == Placeholder.BODY }.setText("say this")
        }
        val out = edited(bytes) { duplicateSlide(0) }
        slides(out) { all ->
            for (s in all) {
                assertEquals(listOf("say this"), s.notes.placeholders.filter { it.placeholder == Placeholder.BODY }.map { it.text })
                val back = s.notes.packagePart.getRelationshipsByType(XSLFRelation.SLIDE.relation).single()
                assertEquals(s.packagePart.partName.uri, back.targetURI)
            }
            val notes = all.map { s -> s.packagePart.getRelationshipsByType(XSLFRelation.NOTES.relation).map { it.targetURI } }
            assertEquals("one notes page belongs to one slide", emptySet<Any>(), notes[0].toSet() intersect notes[1].toSet())
        }
    }

    @Test
    fun aTextBoxAddedToADuplicate_isSavedThere() {
        val out = edited(abc()) {
            duplicateSlide(0)
            addTextBox()
            type("note", 1)
            duplicateSlide(1)
        }
        assertEquals(listOf(listOf("A"), listOf("A", "note"), listOf("A", "note"), listOf("B"), listOf("C")), PptFixtures.texts(out))
        slides(out) { all ->
            for (slide in all) {
                val ids = slide.shapes.map { it.shapeId }
                assertEquals("shape ids are unique on a slide", ids.distinct(), ids)
            }
        }
    }

    @Test
    fun newSlidesAndTextBoxes_areValidAndPlaced() {
        val out = edited(abc()) {
            addTextBox()
            addTextBox()
            addSlide(PptDocument.PresetLayout.TITLE)
        }
        slides(out) { all ->
            assertEquals(3, all[0].shapes.size)
            for (slide in all.take(2)) {
                val ids = slide.shapes.map { it.shapeId }
                assertEquals("shape ids are unique on a slide", ids.distinct(), ids)
                for (shape in slide.shapes.map { it.xmlObject as CTShape }) {
                    assertTrue(shape.xmlText(), shape.validate())
                }
            }
            assertTrue(all[1].shapes.all { (it.xmlObject as CTShape).spPr.xfrm.ext.cx > 0 })
        }
    }

    // New text in a right to left deck

    @Test
    fun newText_takesTheDirectionOfTheDecksText() {
        val rtl = deck { createSlide().box("""<a:pPr algn="r" rtl="1"/><a:r><a:rPr lang="ar-SA"/><a:t>مرحبا</a:t></a:r>""") }
        val out = edited(rtl) {
            addTextBox()
            type("نص\nآخر", 1)
            addSlide(PptDocument.PresetLayout.TITLE)
        }
        for (p in paragraphs(out, 0, 1) + paragraphs(out, 1, 0) + paragraphs(out, 1, 1)) {
            assertTrue(p.pPr.rtl)
            assertEquals("r", p.pPr.algn.toString())
        }
        val ltr = edited(abc()) { addTextBox() }
        assertFalse(paragraphs(ltr, 0, 1)[0].pPr?.isSetRtl ?: false)
    }

    private companion object {
        const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
        const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        const val MC = "http://schemas.openxmlformats.org/markup-compatibility/2006"
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
    }
}

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import java.io.File
import org.apache.poi.xslf.usermodel.SlideLayout
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFSlide
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.xmlbeans.XmlOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextListStyle
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextParagraph
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A slide's paragraphs read in the direction the file saves. `rtl` sets the reading order only:
 * `algn` names a side of the box, and `l` is the left one in either direction.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PptDirectionTest {

    private lateinit var dir: File

    @Before
    fun makeDir() {
        dir = File("build/tmp/ppt-direction-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        dir.deleteRecursively()
    }

    private val contentOnly = XmlOptions().setLoadReplaceDocumentElement(null)

    private fun paragraph(xml: String): CTTextParagraph =
        CTTextParagraph.Factory.parse("""<a:p xmlns:a="$A">$xml</a:p>""", contentOnly)

    private fun XSLFSlide.box(vararg paragraphs: String): XSLFTextShape = createTextBox().also { box ->
        box.setText("x")
        (box.xmlObject as CTShape).txBody.setPArray(paragraphs.map { paragraph(it) }.toTypedArray())
    }

    private fun deck(build: XMLSlideShow.() -> Unit): ByteArray = PptFixtures.bytesOf(PptFixtures.themed().apply(build))

    private fun shapes(bytes: ByteArray) = PptDocument.read(bytes).slideModels[0].shapes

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

    private fun save(vm: PptEditorViewModel): ByteArray {
        var ok: Boolean? = null
        vm.save { success, _ -> ok = success }
        waitFor { ok != null }
        assertEquals(true, ok)
        return File(dir, "deck.pptx").readBytes()
    }

    private fun savedParagraphs(bytes: ByteArray, shape: Int = 0): List<CTTextParagraph> =
        PptFixtures.reopen(bytes).use { ppt ->
            ppt.slides[0].xmlObject.cSld.spTree.spList[shape].txBody.pList.map { it.copy() as CTTextParagraph }
        }

    private fun PptEditorViewModel.type(text: String, shape: Int = 0) =
        updateShapeValue(shape, TextFieldValue(text, TextRange(text.length)))

    /** The direction each paragraph of a shape is shown in. */
    private fun PptEditorViewModel.directions(shape: Int = 0) =
        currentShapes[shape].textValue.annotatedString.paragraphStyles.map { it.item.textDirection }

    private fun PptEditorViewModel.sides(shape: Int = 0) =
        currentShapes[shape].textValue.annotatedString.paragraphStyles.map { it.item.textAlign }

    // Reading

    @Test
    fun aParagraph_readsInItsOwnDirection() {
        val shape = shapes(deck { createSlide().box(RTL_LEFT, RTL_RIGHT, LTR_LEFT, "<a:r><a:t>none</a:t></a:r>") })[0]
        assertEquals(listOf(true, true, false, false), shape.rightToLeft)
        assertEquals(listOf("l", "r", "l", "l"), shape.alignments)
    }

    @Test
    fun aParagraph_inheritsTheDirectionOfItsShapesListStyle() {
        val bytes = deck {
            val box = createSlide().box("<a:r><a:t>שלום</a:t></a:r>", """<a:pPr rtl="0"/><a:r><a:t>Hello</a:t></a:r>""")
            (box.xmlObject as CTShape).txBody.lstStyle =
                CTTextListStyle.Factory.parse("""<a:lstStyle xmlns:a="$A"><a:lvl1pPr rtl="1"/></a:lstStyle>""", contentOnly)
        }
        assertEquals(listOf(true, false), shapes(bytes)[0].rightToLeft)
    }

    @Test
    fun aTextBox_inheritsTheDirectionOfThePresentation() {
        val bytes = deck {
            ctPresentation.defaultTextStyle.lvl1PPr.rtl = true
            createSlide().box("<a:r><a:t>שלום</a:t></a:r>")
        }
        assertEquals(listOf(true), shapes(bytes)[0].rightToLeft)
    }

    @Test
    fun aPlaceholder_inheritsTheDirectionOfTheMaster() {
        val bytes = deck {
            slideMasters[0].xmlObject.txStyles.titleStyle.lvl1PPr.rtl = true
            val slide = createSlide(slideMasters[0].getLayout(SlideLayout.TITLE_AND_CONTENT))
            slide.placeholders.forEach { it.setText("שלום") }
        }
        assertEquals(listOf(listOf(true), listOf(false)), shapes(bytes).take(2).map { it.rightToLeft })
    }

    @Test
    fun aNewTextBoxBesideLeftToRightText_staysLeftToRightWhereTheDeckDefaultsToRightToLeft() {
        val vm = open(
            deck {
                ctPresentation.defaultTextStyle.lvl1PPr.rtl = true
                createSlide().box(LTR_LEFT)
            },
        )
        vm.addTextBox()
        assertEquals(listOf(TextDirection.Ltr), vm.directions(1))
        assertEquals(listOf(false), shapes(save(vm))[1].rightToLeft)
    }

    @Test
    fun aParagraphTypedAnew_isSavedInTheDirectionItIsShownIn() {
        val vm = open(deck { createSlide().box(RTL_RIGHT, LTR_LEFT) })
        vm.type("שלום\n")
        vm.type("שלום\nחדש")
        assertEquals(listOf(TextDirection.Rtl, TextDirection.Rtl), vm.directions())
        assertEquals(listOf(true, true), savedParagraphs(save(vm)).map { it.pPr.rtl })
    }

    @Test
    fun aTable_readsInItsOwnDirection() {
        fun table(rtl: Boolean) = PptDocument.read(
            deck {
                val table = createSlide().createTable(1, 2)
                table.ctTable.let { (it.tblPr ?: it.addNewTblPr()).rtl = rtl }
            },
        ).slideModels[0].decorations.filterIsInstance<PptDocument.TableDecoration>().single()
        assertTrue(table(true).rightToLeft)
        assertFalse(table(false).rightToLeft)
    }

    // Showing

    @Test
    fun everyParagraph_isShownInAStatedDirection_onTheSideTheFileNames() {
        val vm = open(deck { createSlide().box(RTL_LEFT, RTL_RIGHT, LTR_LEFT, "<a:r><a:t>none</a:t></a:r>") })
        assertEquals(listOf(TextDirection.Rtl, TextDirection.Rtl, TextDirection.Ltr, TextDirection.Ltr), vm.directions())
        assertEquals(listOf(TextAlign.Left, TextAlign.Right, TextAlign.Left, TextAlign.Left), vm.sides())
    }

    // Editing and saving

    @Test
    fun typing_keepsTheDirectionOfEachParagraph() {
        val vm = open(deck { createSlide().box(RTL_RIGHT, LTR_LEFT) })
        vm.type("שלום!\nעוד\nHello")
        assertEquals(listOf(TextDirection.Rtl, TextDirection.Rtl, TextDirection.Ltr), vm.directions())
        val saved = savedParagraphs(save(vm))
        assertEquals(listOf(true, true, false), saved.map { it.pPr.rtl })
        assertEquals(listOf("r", "r", "l"), saved.map { it.pPr.algn.toString() })
    }

    @Test
    fun emptyingAShapeAndTypingAgain_keepsItsDirection() {
        val vm = open(deck { createSlide().box(RTL_RIGHT) })
        vm.type("")
        vm.type("חדש")
        assertEquals(listOf(TextDirection.Rtl), vm.directions())
        assertTrue(savedParagraphs(save(vm))[0].pPr.rtl)
    }

    @Test
    fun aligningARightToLeftParagraph_writesTheSideAndKeepsTheDirection() {
        val vm = open(deck { createSlide().box(RTL_RIGHT) })
        vm.selectShape(0)
        vm.setAlignment(TextAlign.Left)
        assertEquals(listOf(TextDirection.Rtl), vm.directions())
        val properties = savedParagraphs(save(vm))[0].pPr
        assertEquals("l", properties.algn.toString())
        assertTrue(properties.rtl)
    }

    @Test
    fun restylingText_keepsItsDirection() {
        val vm = open(deck { createSlide().box(RTL_RIGHT) })
        vm.selectShape(0)
        vm.updateShapeValue(0, vm.currentShapes[0].textValue.copy(selection = TextRange(0, 4)))
        vm.toggleBold()
        assertEquals(listOf(TextDirection.Rtl), vm.directions())
    }

    @Test
    fun aNewTextBox_isShownInTheDirectionItIsSavedIn() {
        val vm = open(deck { createSlide().box(RTL_RIGHT) })
        vm.addTextBox()
        vm.type("חדש", 1)
        assertEquals(listOf(TextDirection.Rtl), vm.directions(1))
        assertEquals(listOf(TextAlign.Right), vm.sides(1))
        val properties = savedParagraphs(save(vm), 1)[0].pPr
        assertTrue(properties.rtl)
        assertEquals("r", properties.algn.toString())
    }

    private companion object {
        const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
        const val RTL_LEFT = """<a:pPr algn="l" rtl="1"/><a:r><a:t>שלום</a:t></a:r>"""
        const val RTL_RIGHT = """<a:pPr algn="r" rtl="1"/><a:r><a:t>שלום</a:t></a:r>"""
        const val LTR_LEFT = """<a:pPr algn="l" rtl="0"/><a:r><a:t>Hello</a:t></a:r>"""
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 5L
    }
}

package dev.kern.editors.pptx

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.i18n.UiText
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.ByteArrayOutputStream
import java.io.File
import org.apache.poi.openxml4j.opc.PackagingURIHelper
import org.apache.poi.openxml4j.opc.TargetMode
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFRelation
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape

/** Saving slides on Android's own runtime, and typing through the real text field. */
@RunWith(AndroidJUnit4::class)
class PptSaveInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var deck: File
    private lateinit var vm: PptEditorViewModel

    @Before
    fun prepare() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext.applicationContext as Application
        // A name of its own for each test: a deck opens at the slide it was left at.
        deck = File.createTempFile("slide-save-test", ".pptx", app.cacheDir)
        instrumentation.runOnMainSync { vm = PptEditorViewModel(app) }
    }

    @After
    fun deleteDeck() {
        deck.delete()
    }

    /** One text box, "see " + a link + a line break + "page " + a slide number field, and speaker notes. */
    private fun sample(): ByteArray = ByteArrayOutputStream().also { out ->
        // POI's createTextBox cannot run on Android, so Kern makes the box.
        val empty = ByteArrayOutputStream().also { blank -> XMLSlideShow().use { it.write(blank) } }.toByteArray()
        val start = PptDocument.applyEditsAndSerialize(
            empty,
            slideOps = listOf(PptDocument.InsertSlide(0, PptDocument.PresetLayout.BLANK), PptDocument.AddTextBox(0, "see ")),
            boundsEdits = mapOf((0 to 0) to PptDocument.ShapeBounds(50f, 50f, 300f, 100f)),
        )
        XMLSlideShow(start.inputStream()).use { show ->
            val slide = show.slides.single()
            val box = slide.shapes.single() as XSLFTextShape
            val paragraph = box.textParagraphs[0]
            paragraph.addNewTextRun().also { it.setText("link"); it.createHyperlink().address = "https://example.com" }
            paragraph.addLineBreak()
            paragraph.addNewTextRun().setText("page ")
            (box.xmlObject as CTShape).txBody.getPArray(0).addNewFld().apply {
                id = "{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}"
                type = "slidenum"
                t = "1"
            }
            val name = PackagingURIHelper.createPartName("/ppt/notesSlides/notesSlide1.xml")
            val notes = slide.packagePart.`package`.createPart(name, XSLFRelation.NOTES.contentType)
            notes.outputStream.use { it.write(NOTES.toByteArray()) }
            notes.addRelationship(slide.packagePart.partName, TargetMode.INTERNAL, XSLFRelation.SLIDE.relation)
            slide.packagePart.addRelationship(name, TargetMode.INTERNAL, XSLFRelation.NOTES.relation)
            show.write(out)
        }
    }.toByteArray()

    /** Opens the sample deck, makes [edit] and saves; the deck's slides as text. */
    private fun savedAfter(edit: PptEditorViewModel.() -> Unit): List<List<String>> {
        InstrumentationRegistry.getInstrumentation().context.assets.open("kern-sample.pptx")
            .use { input -> deck.outputStream().use { input.copyTo(it) } }
        compose.runOnUiThread { vm.start(Uri.fromFile(deck).toString()) }
        compose.waitUntil(WAIT_MS) { !vm.loading }
        var result: Pair<Boolean, UiText?>? = null
        compose.runOnUiThread {
            vm.edit()
            vm.save { ok, message -> result = ok to message }
        }
        compose.waitUntil(WAIT_MS) { result != null }
        assertEquals(true to null, result)
        return PptDocument.read(deck.readBytes()).slides
    }

    @Test
    fun aNewTextBox_isSaved() {
        val slides = savedAfter {
            addTextBox()
            updateShapeValue(currentShapes.lastIndex, TextFieldValue("note"))
        }
        assertEquals("note", slides[0].last())
    }

    @Test
    fun aNewSlideOfEachLayout_isSaved() {
        val slides = savedAfter { for (layout in PptDocument.PresetLayout.entries) addSlide(layout) }
        assertEquals(PptDocument.PresetLayout.entries.map { it.placeholderTexts }, slides.subList(1, 1 + PptDocument.PresetLayout.entries.size))
    }

    @Test
    fun aDuplicateOfEverySlide_isSaved() {
        var before = 0
        val slides = savedAfter {
            before = slideCount
            for (i in slideCount - 1 downTo 0) duplicateSlide(i)
        }
        assertEquals(before * 2, slides.size)
        for (i in slides.indices step 2) assertEquals(slides[i], slides[i + 1])
    }

    @Test
    fun typingThenDuplicatingThenSaving_keepsTheRest() {
        deck.writeBytes(sample())
        val settings = KernSettings.create(app)
        val route = Uri.fromFile(deck).toString()
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme { PptEditorScreen(route, vm = vm) }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText("see", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("see", substring = true) and hasSetTextAction()).performTextInput("!")
        compose.waitForIdle()
        val typed = vm.currentShapes[0].textValue.text
        assertEquals("see link\npage 1".length + 1, typed.length)

        var saved: Boolean? = null
        compose.runOnUiThread {
            vm.duplicateSlide(0)
            vm.deleteSlide(0)
            vm.undo()
            vm.save { ok, _ -> saved = ok }
        }
        compose.waitUntil(WAIT_MS) { saved != null }
        assertEquals(true, saved)

        XMLSlideShow(deck.inputStream()).use { show ->
            assertEquals(2, show.slides.size)
            for (slide in show.slides) {
                val paragraph = (slide.shapes.single().xmlObject as CTShape).txBody.pList.single()
                assertEquals(1, paragraph.sizeOfBrArray())
                assertEquals("slidenum", paragraph.getFldArray(0).type)
                val link = paragraph.rList.single { it.rPr?.hlinkClick != null }
                assertEquals("link", link.t)
                assertEquals("https://example.com", slide.packagePart.getRelationship(link.rPr.hlinkClick.id).targetURI.toString())
            }
            val notes = show.slides.map { it.packagePart.getRelationshipsByType(XSLFRelation.NOTES.relation).single().targetURI }
            assertEquals("each slide has its own notes page", 2, notes.distinct().size)
        }
        assertEquals(listOf(listOf(typed), listOf(typed)), PptDocument.read(deck.readBytes()).slides)
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val NOTES =
            """<p:notes xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld></p:notes>"""
    }
}

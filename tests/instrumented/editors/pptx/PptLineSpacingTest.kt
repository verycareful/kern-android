package dev.kern.editors.pptx

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The paragraphs of a slide's text follow each other line by line, with no empty line between them. */
@RunWith(AndroidJUnit4::class)
class PptLineSpacingTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var app: Application
    private lateinit var deck: File
    private lateinit var vm: PptEditorViewModel

    @Before
    fun openABlankSlideWithOneBox() {
        app = instrumentation.targetContext.applicationContext as Application
        deck = File(app.cacheDir, "line-spacing-test.pptx")
        instrumentation.context.assets.open("kern-sample.pptx").use { input -> deck.outputStream().use { input.copyTo(it) } }
        instrumentation.runOnMainSync { vm = PptEditorViewModel(app) }
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme { PptEditorScreen(Uri.fromFile(deck).toString(), vm = vm) }
            }
        }
        compose.waitUntil(WAIT_MS) { !vm.loading }
        onMain {
            vm.addSlide(PptDocument.PresetLayout.BLANK)
            vm.addTextBox()
        }
    }

    @After
    fun deleteDeck() {
        deck.delete()
    }

    private fun onMain(action: () -> Unit) {
        instrumentation.runOnMainSync(action)
        compose.waitForIdle()
    }

    private fun type(text: String) = onMain { vm.updateShapeValue(0, TextFieldValue(text, TextRange(text.length))) }

    /** Types [text] at [SIZE_PT], its second paragraph on the right. */
    private fun show(text: String) {
        type(text)
        onMain {
            vm.updateShapeValue(0, vm.currentShapes[0].textValue.copy(selection = TextRange(0, text.length)))
            vm.setFontSize(SIZE_PT)
            vm.updateShapeValue(0, vm.currentShapes[0].textValue.copy(selection = TextRange(text.indexOf('\n') + 1)))
            vm.setAlignment(TextAlign.Right)
        }
    }

    private fun field(): SemanticsNodeInteraction = compose.onNode(hasSetTextAction())

    private fun layout(node: SemanticsNodeInteraction = field()): TextLayoutResult {
        val results = ArrayList<TextLayoutResult>()
        val measure = node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!
        compose.runOnIdle { measure(results) }
        return results.single()
    }

    private fun TextLayoutResult.lines() =
        (0 until lineCount).joinToString { "${getLineStart(it)}..${getLineEnd(it)} ${getLineTop(it)}-${getLineBottom(it)}" }

    private fun TextLayoutResult.caret(offset: Int) = getCursorRect(offset).height

    /** The distance from the line of [from] down to the line of [to]. */
    private fun TextLayoutResult.pitch(from: Int, to: Int) = getCursorRect(to).top - getCursorRect(from).top

    @Test
    fun paragraphs_follow_each_other_line_by_line() {
        show("one\ntwo\nsix")
        val layout = layout()
        assertEquals(layout.lines(), layout.caret(0), layout.pitch(0, 4), TOLERANCE_PX)
        assertEquals(layout.lines(), layout.caret(0), layout.pitch(4, 8), TOLERANCE_PX)
    }

    @Test
    fun an_empty_paragraph_is_one_line_high() {
        show("one\n\nsix")
        val layout = layout()
        assertEquals(layout.lines(), 2 * layout.caret(0), layout.pitch(0, 5), TOLERANCE_PX)
    }

    @Test
    fun an_empty_last_paragraph_is_a_full_line_below() {
        show("one\ntwo\n")
        val layout = layout()
        assertEquals(layout.lines(), layout.caret(0), layout.pitch(4, 8), TOLERANCE_PX)
        assertEquals(layout.lines(), layout.caret(0), layout.caret(8), TOLERANCE_PX)
    }

    @Test
    fun an_emptied_box_keeps_the_height_of_its_text() {
        show("one\ntwo")
        val before = layout().caret(0)
        type("")
        assertEquals(layout().lines(), before, layout().caret(0), TOLERANCE_PX)
    }

    @Test
    fun a_tap_past_the_end_of_a_paragraph_puts_the_caret_at_its_end() {
        show("one\ntwo\nsix")
        onMain { vm.updateShapeValue(0, vm.currentShapes[0].textValue.copy(selection = TextRange(0))) }
        val line = layout().getCursorRect(0)
        field().performTouchInput { click(Offset(width * 0.6f, line.center.y)) }
        compose.waitForIdle()
        assertEquals(TextRange(3), vm.currentShapes[0].textValue.selection)
    }

    private companion object {
        const val SIZE_PT = 28f
        const val TOLERANCE_PX = 2f
        const val WAIT_MS = 20_000L
    }
}

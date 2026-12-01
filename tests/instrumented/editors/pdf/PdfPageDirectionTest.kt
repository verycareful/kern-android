package dev.kern.editors.pdf

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A page is a picture with fixed coordinates: whatever is laid over it sits where the page has it,
 * and a handle follows the finger, in a right to left app as in a left to right one.
 */
@RunWith(AndroidJUnit4::class)
class PdfPageDirectionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var dir: File
    private lateinit var path: String
    private lateinit var vm: PdfEditorViewModel

    @Before
    fun open() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext.applicationContext as Application
        dir = File(app.cacheDir, "page-direction-test").apply { deleteRecursively(); mkdirs() }
        File(app.cacheDir, "pdf-session").deleteRecursively()
        path = "file://" + TestPdfs.withEditableText(File(dir, "one.pdf"), 1).absolutePath
        instrumentation.runOnMainSync {
            vm = PdfEditorViewModel(app)
            vm.start(path)
        }
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (vm.loading || vm.unavailableReason != null) {
            check(System.currentTimeMillis() < deadline) { "Timed out waiting for the PDF to open" }
            Thread.sleep(25)
        }
    }

    @After
    fun close() {
        dir.deleteRecursively()
    }

    private fun show(direction: LayoutDirection) {
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings, LocalLayoutDirection provides direction) {
                KernTheme { PdfEditorScreen(filePath = path, onOpenCopy = {}, vm = vm) }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithContentDescription(pageName()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun pageName() = app.getString(R.string.pdf_page_description, 1)

    private fun pageBounds(): Rect = compose.onNodeWithContentDescription(pageName()).fetchSemanticsNode().boundsInRoot

    private fun fieldBounds(): Rect = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot

    private fun overlayLineSitsOnItsPrintedLine(direction: LayoutDirection) {
        show(direction)
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText("page 1").fetchSemanticsNodes().isNotEmpty() }
        val printed = runBlocking { vm.pageLines(0) }.single().rect
        val page = pageBounds()
        val line = compose.onNodeWithText("page 1").fetchSemanticsNode().positionInRoot
        assertEquals(page.left + printed.left * page.width, line.x, TOLERANCE_PX)
    }

    private fun openField(direction: LayoutDirection) {
        show(direction)
        compose.onNodeWithContentDescription(app.getString(R.string.pdf_actions)).performClick()
        compose.onNodeWithText(app.getString(R.string.pdf_action_edit_text)).performClick()
        compose.waitForIdle()
        val box = runBlocking { vm.blocksOf(0) }!!.blocks.single().box
        compose.onNodeWithContentDescription(pageName()).performTouchInput {
            click(Offset((box.left + box.right) / 2 * width, (box.top + box.bottom) / 2 * height))
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun fieldOpensOverItsBlock(direction: LayoutDirection) {
        openField(direction)
        val box = runBlocking { vm.blocksOf(0) }!!.blocks.single().box
        val page = pageBounds()
        // The block starts near the left edge; the field starts there, inside its side handle.
        val expected = page.left + box.left * page.width
        val field = fieldBounds()
        assertTrue("field starts at ${field.left}, block at $expected", field.left in expected..(expected + HANDLE_ALLOWANCE * page.width))
    }

    private fun moveHandleCarriesTheFieldWithTheFinger(direction: LayoutDirection) {
        openField(direction)
        val modelBefore = vm.textEdit!!.boxLeft
        val before = fieldBounds().left
        compose.onNodeWithContentDescription(app.getString(R.string.pdf_text_handle_move)).performTouchInput {
            swipe(center, center + Offset(pageBounds().width * DRAG_FRACTION, 0f), durationMillis = 300)
        }
        compose.waitForIdle()
        assertTrue("model went from $modelBefore to ${vm.textEdit!!.boxLeft}", vm.textEdit!!.boxLeft > modelBefore)
        assertTrue("field went from $before to ${fieldBounds().left}", fieldBounds().left > before)
    }

    @Test
    fun left_to_right_a_line_of_selectable_text_sits_on_its_printed_line() = overlayLineSitsOnItsPrintedLine(LayoutDirection.Ltr)

    @Test
    fun right_to_left_a_line_of_selectable_text_sits_on_its_printed_line() = overlayLineSitsOnItsPrintedLine(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_text_field_opens_over_its_block() = fieldOpensOverItsBlock(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_text_field_opens_over_its_block() = fieldOpensOverItsBlock(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_move_handle_carries_the_field_with_the_finger() = moveHandleCarriesTheFieldWithTheFinger(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_move_handle_carries_the_field_with_the_finger() = moveHandleCarriesTheFieldWithTheFinger(LayoutDirection.Rtl)

    private companion object {
        const val WAIT_MS = 20_000L
        const val TOLERANCE_PX = 3f
        const val HANDLE_ALLOWANCE = 0.06f
        const val DRAG_FRACTION = 0.3f
    }
}

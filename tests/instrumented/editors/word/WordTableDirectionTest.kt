package dev.kern.editors.word

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A table's first column is at the left, or at the right in a table the file says runs from there, in
 * its preview and in its editor, in a right to left app as in a left to right one. Column left and
 * Column right insert on the side they name.
 */
@RunWith(AndroidJUnit4::class)
class WordTableDirectionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var document: File
    private lateinit var vm: WordEditorViewModel

    @Before
    fun writeDocument() = writeDocument(tableRightToLeft = false)

    private fun writeDocument(tableRightToLeft: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        app = instrumentation.targetContext.applicationContext as Application
        document = File(app.cacheDir, "table-direction-test.docx")
        XWPFDocument().use { doc ->
            val table = doc.createTable(1, CELLS.size)
            if (tableRightToLeft) table.ctTbl.tblPr.addNewBidiVisual()
            val row = table.getRow(0)
            CELLS.forEachIndexed { index, text -> row.getCell(index).setText(text) }
            document.outputStream().use { doc.write(it) }
        }
        instrumentation.runOnMainSync { vm = WordEditorViewModel(app) }
    }

    @After
    fun deleteDocument() {
        document.delete()
    }

    private fun show(direction: LayoutDirection) {
        val settings = KernSettings.create(app)
        val route = Uri.fromFile(document).toString()
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings, LocalLayoutDirection provides direction) {
                KernTheme { WordEditorScreen(route, vm = vm) }
            }
        }
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText(CELLS[0]).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun previewLeft(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.x

    /** A cell of the table editor: the preview's cells take no click, and the input field takes text. */
    private fun editorCell(text: String) = compose.onNode(hasText(text) and hasClickAction() and hasSetTextAction().not())

    private fun editorLeft(text: String) = editorCell(text).fetchSemanticsNode().positionInRoot.x

    private fun openTableEditor() {
        compose.onNodeWithContentDescription(app.getString(R.string.word_table_edit)).performClick()
        compose.waitForIdle()
    }

    private fun previewColumnsRunFromTheLeft(direction: LayoutDirection) {
        show(direction)
        val lefts = CELLS.map(::previewLeft)
        assertTrue("preview columns at $lefts", lefts == lefts.sorted())
    }

    private fun editorColumnsRunFromTheLeft(direction: LayoutDirection) {
        show(direction)
        openTableEditor()
        val lefts = CELLS.map(::editorLeft)
        assertTrue("editor columns at $lefts", lefts == lefts.sorted())
    }

    /** Selects the middle cell, presses the button named [button] and returns where the new cell landed. */
    private fun insertColumnBesideTheMiddle(direction: LayoutDirection, button: Int): Float {
        show(direction)
        openTableEditor()
        editorCell(CELLS[1]).performClick()
        compose.onNodeWithContentDescription(app.getString(button)).performClick()
        compose.waitForIdle()
        return editorLeft(BLANK_CELL)
    }

    private fun columnLeftInsertsOnTheLeft(direction: LayoutDirection) {
        val new = insertColumnBesideTheMiddle(direction, R.string.word_col_left_desc)
        val first = editorLeft(CELLS[0])
        val middle = editorLeft(CELLS[1])
        assertTrue("new cell at $new, between $first and $middle", new > first && new < middle)
    }

    private fun columnRightInsertsOnTheRight(direction: LayoutDirection) {
        val new = insertColumnBesideTheMiddle(direction, R.string.word_col_right_desc)
        val middle = editorLeft(CELLS[1])
        val last = editorLeft(CELLS[2])
        assertTrue("new cell at $new, between $middle and $last", new > middle && new < last)
    }

    @Test
    fun left_to_right_preview_columns_run_from_the_left() = previewColumnsRunFromTheLeft(LayoutDirection.Ltr)

    @Test
    fun right_to_left_preview_columns_run_from_the_left() = previewColumnsRunFromTheLeft(LayoutDirection.Rtl)

    @Test
    fun left_to_right_editor_columns_run_from_the_left() = editorColumnsRunFromTheLeft(LayoutDirection.Ltr)

    @Test
    fun right_to_left_editor_columns_run_from_the_left() = editorColumnsRunFromTheLeft(LayoutDirection.Rtl)

    @Test
    fun left_to_right_column_left_inserts_on_the_left() = columnLeftInsertsOnTheLeft(LayoutDirection.Ltr)

    @Test
    fun right_to_left_column_left_inserts_on_the_left() = columnLeftInsertsOnTheLeft(LayoutDirection.Rtl)

    @Test
    fun left_to_right_column_right_inserts_on_the_right() = columnRightInsertsOnTheRight(LayoutDirection.Ltr)

    @Test
    fun right_to_left_column_right_inserts_on_the_right() = columnRightInsertsOnTheRight(LayoutDirection.Rtl)

    private fun rightToLeftTableRunsFromTheRight(direction: LayoutDirection) {
        writeDocument(tableRightToLeft = true)
        show(direction)
        val preview = CELLS.map(::previewLeft)
        assertTrue("preview columns at $preview", preview == preview.sortedDescending())
        openTableEditor()
        val editor = CELLS.map(::editorLeft)
        assertTrue("editor columns at $editor", editor == editor.sortedDescending())
    }

    private fun rightToLeftTableInsertsOnTheNamedSide(direction: LayoutDirection) {
        writeDocument(tableRightToLeft = true)
        val new = insertColumnBesideTheMiddle(direction, R.string.word_col_left_desc)
        val middle = editorLeft(CELLS[1])
        val last = editorLeft(CELLS[2])
        assertTrue("new cell at $new, between $last and $middle", new > last && new < middle)
    }

    @Test
    fun a_right_to_left_table_runs_from_the_right_in_a_left_to_right_app() = rightToLeftTableRunsFromTheRight(LayoutDirection.Ltr)

    @Test
    fun a_right_to_left_table_runs_from_the_right_in_a_right_to_left_app() = rightToLeftTableRunsFromTheRight(LayoutDirection.Rtl)

    @Test
    fun a_right_to_left_table_inserts_on_the_named_side_in_a_left_to_right_app() =
        rightToLeftTableInsertsOnTheNamedSide(LayoutDirection.Ltr)

    @Test
    fun a_right_to_left_table_inserts_on_the_named_side_in_a_right_to_left_app() =
        rightToLeftTableInsertsOnTheNamedSide(LayoutDirection.Rtl)

    private companion object {
        val CELLS = listOf("one", "two", "three")

        /** What an empty cell shows. */
        const val BLANK_CELL = "-"
        const val WAIT_MS = 20_000L
    }
}

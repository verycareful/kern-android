// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.kern.R
import dev.kern.shared.find.FindState
import dev.kern.shared.find.GridFindTarget
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.layout.BOTTOM_BARS_TAG
import dev.kern.shared.ui.layout.SIDE_STRIP_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Where the sheet tabs, the cell bar and the tools of Excel and CSV sit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class GridEditorLayoutTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var sheet by mutableIntStateOf(0)
    private val find = FindState()

    private val finder = object : GridFindTarget {
        override val find = this@GridEditorLayoutTest.find
        override val matchCount = 0
        override val currentCell = null
        override fun cellMark(sheet: Int, row: Int, col: Int) = dev.kern.shared.find.FindMark.NONE
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun show(sheets: List<String> = listOf("Q1 Sales", "Budget 2026")) {
        compose.setContent {
            KernTheme {
                GridEditorScreen(
                    title = "budget.xlsx",
                    file = null,
                    dirty = false,
                    loading = false,
                    error = null,
                    hue = Color.Red,
                    rows = listOf(listOf("Rep Name", "Region"), listOf("Mia", "DACH")),
                    selectedRow = 0,
                    selectedCol = 0,
                    selectedValue = "Rep Name",
                    onSelect = { _, _ -> },
                    onEditSelected = {},
                    onSave = {},
                    exportMimeType = "text/csv",
                    exportFileName = "a.csv",
                    onExportToUri = { _, _ -> },
                    onAddRow = {},
                    onAddColumn = {},
                    sheetNames = sheets,
                    currentSheet = sheet,
                    onSelectSheet = { sheet = it },
                    find = finder,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun bounds(description: String) = compose.onNodeWithContentDescription(description).getBoundsInRoot()

    private fun assertDeadToolsGone() {
        for (id in listOf(R.string.common_undo, R.string.common_redo, R.string.grid_sort, R.string.grid_filter)) {
            compose.onNodeWithContentDescription(text(id)).assertDoesNotExist()
        }
    }

    @Test
    fun excel_in_portrait_has_the_cell_bar_and_tools_at_the_bottom_above_the_sheet_tabs() {
        show()
        val cell = compose.onNodeWithText("=").getBoundsInRoot()
        val rowTool = bounds(text(R.string.grid_insert_row))
        val tab = compose.onNodeWithText("Budget 2026").getBoundsInRoot()
        val header = compose.onNodeWithText("B").getBoundsInRoot()
        assertTrue("the cell bar $cell is not below the grid", cell.top > header.bottom)
        assertTrue("$cell is not above $rowTool", cell.bottom <= rowTool.top)
        assertTrue("$rowTool is not above $tab", rowTool.bottom <= tab.top)
        compose.onNodeWithTag(SIDE_STRIP_TAG).assertDoesNotExist()
        assertDeadToolsGone()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun excel_in_landscape_has_one_strip_on_the_right_and_the_cell_bar_under_the_grid() {
        show()
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        val cell = compose.onNodeWithText("=").getBoundsInRoot()
        val counter = compose.onNodeWithContentDescription(text(R.string.grid_sheets)).getBoundsInRoot()
        assertTrue(cell.right <= strip.left)
        assertTrue(cell.top > compose.onNodeWithText("B").getBoundsInRoot().bottom)
        assertTrue(counter.left >= strip.left)
        assertTrue(bounds(text(R.string.grid_insert_row)).left >= strip.left)
        compose.onNodeWithText("Budget 2026").assertDoesNotExist()
        assertDeadToolsGone()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun in_landscape_the_sheet_counter_opens_every_sheet() {
        show()
        compose.onNodeWithText("1 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.grid_sheets)).performClick()
        compose.waitForIdle()
        // Under Robolectric a touch does not reach a sheet's window.
        compose.onNodeWithText("Budget 2026").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, sheet)
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
    }

    @Test
    fun csv_in_portrait_has_no_tabs_and_both_bars_at_the_bottom() {
        show(sheets = emptyList())
        val cell = compose.onNodeWithText("=").getBoundsInRoot()
        val rowTool = bounds(text(R.string.grid_insert_row))
        assertTrue(cell.top > compose.onNodeWithText("B").getBoundsInRoot().bottom)
        assertTrue(cell.bottom <= rowTool.top)
        assertDeadToolsGone()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun csv_in_landscape_has_tools_in_the_strip_and_no_counter() {
        show(sheets = emptyList())
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        assertTrue(bounds(text(R.string.grid_insert_row)).left >= strip.left)
        compose.onNodeWithContentDescription(text(R.string.grid_sheets)).assertDoesNotExist()
    }

    @Test
    fun while_typing_in_the_find_field_the_bottom_rows_step_aside() {
        show()
        compose.runOnIdle { find.open() }
        compose.waitForIdle()
        compose.onNodeWithText("=").assertDoesNotExist()
        compose.onNodeWithContentDescription(text(R.string.grid_insert_row)).assertDoesNotExist()
        compose.onNodeWithText("Budget 2026").assertDoesNotExist()
        compose.onNodeWithTag(BOTTOM_BARS_TAG).assertExists()
        compose.runOnIdle { find.close() }
        compose.waitForIdle()
        compose.onNodeWithText("Budget 2026").assertIsDisplayed()
    }
}

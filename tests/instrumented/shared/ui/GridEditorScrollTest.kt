package dev.kern.shared.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.shared.CellMerge
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A sheet where every row has a height of its own and some cells are merged scrolls by moving the
 * cells on screen, not by drawing each of them again, and keeps its rows, numbers and merges lined up.
 */
@RunWith(AndroidJUnit4::class)
class GridEditorScrollTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** How many times a cell was drawn: each cell asks once for its text direction when it is. */
    private var cellsDrawn = 0

    private fun show() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val settings = KernSettings.create(app)
        val rows = List(ROWS) { r -> List(COLUMNS) { c -> "r${r}c$c" } }
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme {
                    GridEditorScreen(
                        title = "grid",
                        file = null,
                        dirty = false,
                        loading = false,
                        error = null,
                        hue = Color.Red,
                        rows = rows,
                        selectedRow = 0,
                        selectedCol = 0,
                        selectedValue = "",
                        onSelect = { _, _ -> },
                        onEditSelected = {},
                        onSave = {},
                        exportMimeType = "text/csv",
                        exportFileName = "grid.csv",
                        onExportToUri = { _, _ -> },
                        onAddRow = {},
                        onAddColumn = {},
                        mergedRegions = MERGES,
                        rowHeights = List(ROWS) { it to ROW_HEIGHT_DP }.toMap(),
                        cellRightToLeft = { _, _ ->
                            cellsDrawn++
                            null
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun y(text: String): Float = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    /** The rows whose cell in column B is on screen. */
    private fun rowsOnScreen(): List<Int> = compose.onAllNodesWithText("c1", substring = true).fetchSemanticsNodes()
        .mapNotNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
        .mapNotNull { text -> Regex("r(\\d+)c1").matchEntire(text)?.groupValues?.get(1)?.toInt() }

    /** Drags the sheet up by [px], past the distance a finger moves before it counts as a drag. */
    private fun dragUp(text: String, px: Float) {
        compose.onNodeWithText(text).performTouchInput {
            swipe(center, center - Offset(0f, viewConfiguration.touchSlop + px), durationMillis = DRAG_MS)
        }
        compose.waitForIdle()
    }

    @Test
    fun a_short_drag_moves_the_cells_without_drawing_them_again() {
        show()
        val onScreen = rowsOnScreen().size
        cellsDrawn = 0
        val before = y("r6c1")
        dragUp("r6c1", SHORT_DRAG_PX)
        assertTrue("the cell went from $before to ${y("r6c1")}", y("r6c1") < before)
        // Only the cells that came into view are drawn; the drag lasts many frames.
        assertTrue("$cellsDrawn cells drawn during the drag, with $onScreen in column B", cellsDrawn < onScreen * COLUMNS_ON_SCREEN)
    }

    @Test
    fun rows_numbers_and_merges_stay_lined_up_after_a_long_scroll() {
        show()
        repeat(LONG_DRAGS) {
            // The cell dragged last time may have left the screen, so each drag takes one in the middle.
            val rows = rowsOnScreen().sorted()
            dragUp("r${rows[rows.size / 2]}c1", LONG_DRAG_PX)
        }
        val row = rowsOnScreen().minOrNull() ?: error("no cell of column B is on screen")
        assertTrue("still at row $row", row > LONG_DRAGS)
        val shown = row + 2
        assertEquals("row number ${shown + 1} is beside its cells", y("r${shown}c1"), y("${shown + 1}"), ALIGNMENT_PX)
    }

    @Test
    fun a_merge_whose_origin_scrolled_away_still_shows() {
        show()
        dragUp("r6c1", MERGE_DRAG_PX)
        assertTrue(compose.onAllNodesWithText("r0c3").fetchSemanticsNodes().isEmpty())
        assertEquals(1, compose.onAllNodesWithText("r1c3").fetchSemanticsNodes().size)
    }

    private companion object {
        const val ROWS = 2_000
        const val COLUMNS = 30
        const val COLUMNS_ON_SCREEN = 2
        const val ROW_HEIGHT_DP = 32f
        const val SHORT_DRAG_PX = 20f
        const val LONG_DRAG_PX = 800f
        const val LONG_DRAGS = 3
        const val MERGE_DRAG_PX = 240f
        const val DRAG_MS = 1_000L
        const val ALIGNMENT_PX = 1f

        /** D2:D41 reaches well past the rows that show at once. */
        val MERGES = listOf(CellMerge(1, 40, 3, 3), CellMerge(10, 11, 0, 1))
    }
}

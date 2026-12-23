package dev.kern.shared.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A grid has fixed coordinates: column A is at the left, or at the right in a sheet the file says runs
 * from there, the cells follow a sideways drag, and a divider follows the finger, in a right to left
 * app as in a left to right one. The widths and heights a divider sets are saved into the file.
 */
@RunWith(AndroidJUnit4::class)
class GridEditorDirectionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var colWidths by mutableStateOf<Map<Int, Float>>(emptyMap())
    private var rowHeights by mutableStateOf<Map<Int, Float>>(emptyMap())

    private fun show(direction: LayoutDirection, sheetRightToLeft: Boolean = false) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val settings = KernSettings.create(app)
        val rows = List(ROWS) { r -> List(COLUMNS) { c -> "r${r}c$c" } }
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings, LocalLayoutDirection provides direction) {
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
                        colWidths = colWidths,
                        rowHeights = rowHeights,
                        onResizeColumn = { c, width -> colWidths = colWidths + (c to width) },
                        onResizeRow = { r, height -> rowHeights = rowHeights + (r to height) },
                        rightToLeft = sheetRightToLeft,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun position(text: String): Offset = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot

    private fun x(text: String) = position(text).x

    private fun y(text: String) = position(text).y

    private fun drag(text: String, by: Offset) {
        compose.onNodeWithText(text).performTouchInput { swipe(center, center + by, durationMillis = DRAG_MS) }
        compose.waitForIdle()
    }

    private fun columnsRunFromTheLeft(direction: LayoutDirection) {
        show(direction)
        assertTrue("A at ${x("A")}, B at ${x("B")}", x("A") < x("B"))
        assertTrue("number at ${x("2")}, first cell at ${x("r1c0")}", x("2") < x("r1c0"))
        assertEquals("the header is over its column", x("r1c0"), x("A"), ALIGNMENT_PX)
    }

    private fun cellsFollowASidewaysDrag(direction: LayoutDirection) {
        show(direction)
        val cell = x("r2c2")
        val header = x("C")
        drag("r2c2", Offset(-PAN_PX, 0f))
        assertTrue("cell went from $cell to ${x("r2c2")}", x("r2c2") < cell)
        assertTrue("header went from $header to ${x("C")}", x("C") < header)
    }

    private fun columnDividerFollowsTheFinger(direction: LayoutDirection) {
        show(direction)
        compose.onNodeWithText("B").performClick()
        val handle = x("<|>")
        drag("<|>", Offset(DRAG_PX, 0f))
        assertTrue("width is ${colWidths[1]}", colWidths.getValue(1) > DEFAULT_WIDTH_DP)
        assertTrue("handle went from $handle to ${x("<|>")}", x("<|>") > handle)
    }

    private fun rowDividerFollowsTheFinger(direction: LayoutDirection) {
        show(direction)
        compose.onNodeWithText("3").performClick()
        val handle = y("↕")
        drag("↕", Offset(0f, DRAG_PX))
        assertTrue("height is ${rowHeights[2]}", rowHeights.getValue(2) > DEFAULT_HEIGHT_DP)
        assertTrue("handle went from $handle to ${y("↕")}", y("↕") > handle)
    }

    /** The row divider reaches the screen's left edge, where a right to left app has its fast scroll strip. */
    private fun rowDividerFollowsTheFingerAtTheScreenEdge(direction: LayoutDirection) {
        show(direction)
        compose.onNodeWithText("3").performClick()
        val handle = compose.onNodeWithText("↕").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput {
            val from = Offset(EDGE_INSET.toPx(), handle.center.y)
            swipe(from, from + Offset(0f, DRAG_PX), durationMillis = DRAG_MS)
        }
        compose.waitForIdle()
        assertTrue("height is ${rowHeights[2]}", (rowHeights[2] ?: DEFAULT_HEIGHT_DP) > DEFAULT_HEIGHT_DP)
    }

    /**
     * Swipes down at [x] from the top of the sheet. Panning the cells that way has nowhere to go, so
     * the first row only leaves the screen if the swipe took the fast scroll bar.
     */
    private fun swipeDownScrollsFast(direction: LayoutDirection, x: TouchInjectionScope.() -> Float): Boolean {
        show(direction)
        compose.onRoot().performTouchInput {
            swipe(Offset(x(), height * 0.4f), Offset(x(), height * 0.7f), durationMillis = DRAG_MS)
        }
        compose.waitForIdle()
        return compose.onAllNodesWithText("r0c0").fetchSemanticsNodes().isEmpty()
    }

    @Test
    fun left_to_right_the_fast_scroll_strip_is_at_the_right_edge() =
        assertTrue(swipeDownScrollsFast(LayoutDirection.Ltr) { width - EDGE_INSET.toPx() })

    @Test
    fun right_to_left_the_fast_scroll_strip_is_beside_the_row_numbers() =
        assertTrue(swipeDownScrollsFast(LayoutDirection.Rtl) { (GUTTER_WIDTH + EDGE_INSET).toPx() })

    @Test
    fun right_to_left_the_row_numbers_take_no_fast_scroll() =
        assertFalse(swipeDownScrollsFast(LayoutDirection.Rtl) { EDGE_INSET.toPx() })

    @Test
    fun left_to_right_columns_run_from_the_left() = columnsRunFromTheLeft(LayoutDirection.Ltr)

    @Test
    fun right_to_left_columns_run_from_the_left() = columnsRunFromTheLeft(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_cells_follow_a_sideways_drag() = cellsFollowASidewaysDrag(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_cells_follow_a_sideways_drag() = cellsFollowASidewaysDrag(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_column_divider_follows_the_finger() = columnDividerFollowsTheFinger(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_column_divider_follows_the_finger() = columnDividerFollowsTheFinger(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_row_divider_follows_the_finger() = rowDividerFollowsTheFinger(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_row_divider_follows_the_finger() = rowDividerFollowsTheFinger(LayoutDirection.Rtl)

    @Test
    fun left_to_right_the_row_divider_works_at_the_screen_edge() =
        rowDividerFollowsTheFingerAtTheScreenEdge(LayoutDirection.Ltr)

    @Test
    fun right_to_left_the_row_divider_works_at_the_screen_edge() =
        rowDividerFollowsTheFingerAtTheScreenEdge(LayoutDirection.Rtl)

    private fun right(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.right

    private fun rightToLeftSheetRunsFromTheRight(direction: LayoutDirection) {
        show(direction, sheetRightToLeft = true)
        assertTrue("A at ${x("A")}, B at ${x("B")}", x("A") > x("B"))
        assertTrue("number at ${x("2")}, first cell at ${x("r1c0")}", x("2") > x("r1c0"))
        assertEquals("the header is over its column", right("r1c0"), right("A"), ALIGNMENT_PX)
    }

    private fun rightToLeftSheetFollowsADrag(direction: LayoutDirection) {
        show(direction, sheetRightToLeft = true)
        val cell = x("r2c1")
        val header = x("B")
        drag("r2c1", Offset(PAN_PX, 0f))
        assertTrue("cell went from $cell to ${x("r2c1")}", x("r2c1") > cell)
        assertTrue("header went from $header to ${x("B")}", x("B") > header)
    }

    /** The divider is on the left of its column there, so moving it left makes the column wider. */
    private fun rightToLeftSheetDividerFollowsTheFinger(direction: LayoutDirection) {
        show(direction, sheetRightToLeft = true)
        compose.onNodeWithText("B").performClick()
        val handle = x("<|>")
        drag("<|>", Offset(-DRAG_PX, 0f))
        assertTrue("width is ${colWidths[1]}", colWidths.getValue(1) > DEFAULT_WIDTH_DP)
        assertTrue("handle went from $handle to ${x("<|>")}", x("<|>") < handle)
    }

    @Test
    fun a_right_to_left_sheet_runs_from_the_right_in_a_left_to_right_app() = rightToLeftSheetRunsFromTheRight(LayoutDirection.Ltr)

    @Test
    fun a_right_to_left_sheet_runs_from_the_right_in_a_right_to_left_app() = rightToLeftSheetRunsFromTheRight(LayoutDirection.Rtl)

    @Test
    fun a_right_to_left_sheet_follows_a_drag_in_a_left_to_right_app() = rightToLeftSheetFollowsADrag(LayoutDirection.Ltr)

    @Test
    fun a_right_to_left_sheet_follows_a_drag_in_a_right_to_left_app() = rightToLeftSheetFollowsADrag(LayoutDirection.Rtl)

    @Test
    fun a_right_to_left_sheets_divider_follows_the_finger_in_a_left_to_right_app() =
        rightToLeftSheetDividerFollowsTheFinger(LayoutDirection.Ltr)

    @Test
    fun a_right_to_left_sheets_divider_follows_the_finger_in_a_right_to_left_app() =
        rightToLeftSheetDividerFollowsTheFinger(LayoutDirection.Rtl)

    @Test
    fun a_right_to_left_sheets_fast_scroll_strip_is_at_the_left_edge() {
        show(LayoutDirection.Ltr, sheetRightToLeft = true)
        compose.onRoot().performTouchInput {
            swipe(Offset(EDGE_INSET.toPx(), height * 0.4f), Offset(EDGE_INSET.toPx(), height * 0.7f), durationMillis = DRAG_MS)
        }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("r0c0").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun a_second_drag_of_a_column_divider_starts_from_the_width_the_first_left() {
        show(LayoutDirection.Ltr)
        compose.onNodeWithText("B").performClick()
        drag("<|>", Offset(DRAG_PX, 0f))
        val first = colWidths.getValue(1)
        drag("<|>", Offset(DRAG_PX, 0f))
        assertTrue("first drag left $first, second left ${colWidths[1]}", colWidths.getValue(1) > first)
    }

    @Test
    fun a_second_drag_of_a_row_divider_starts_from_the_height_the_first_left() {
        show(LayoutDirection.Ltr)
        compose.onNodeWithText("3").performClick()
        drag("↕", Offset(0f, DRAG_PX))
        val first = rowHeights.getValue(2)
        drag("↕", Offset(0f, DRAG_PX))
        assertTrue("first drag left $first, second left ${rowHeights[2]}", rowHeights.getValue(2) > first)
    }

    @Test
    fun a_column_divider_follows_the_finger_after_a_zoom() {
        show(LayoutDirection.Ltr)
        compose.onNodeWithText("B").performClick()
        val columnBefore = x("C") - x("B")
        compose.onRoot().performTouchInput {
            pinch(
                start0 = Offset(width * 0.15f, centerY),
                end0 = Offset(width * 0.35f, centerY),
                start1 = Offset(width * 0.85f, centerY),
                end1 = Offset(width * 0.65f, centerY),
                durationMillis = DRAG_MS,
            )
        }
        compose.waitForIdle()
        val columnAfter = x("C") - x("B")
        assertTrue("the pinch left the column $columnAfter wide, from $columnBefore", columnAfter < columnBefore)
        val handle = x("<|>")
        drag("<|>", Offset(DRAG_PX, 0f))
        // The touch slop is taken out of the drag, so the handle travels a little less than the finger.
        assertTrue("handle went from $handle to ${x("<|>")}", x("<|>") - handle > DRAG_PX * FOLLOWED_SHARE)
    }

    private companion object {
        const val ROWS = 100
        const val COLUMNS = 30
        const val DEFAULT_WIDTH_DP = 108f
        const val DEFAULT_HEIGHT_DP = 40f
        const val DRAG_PX = 150f
        const val PAN_PX = 200f
        const val DRAG_MS = 1_000L
        const val ALIGNMENT_PX = 1f
        const val FOLLOWED_SHARE = 0.7f
        val EDGE_INSET = 8.dp
        val GUTTER_WIDTH = 52.dp
    }
}

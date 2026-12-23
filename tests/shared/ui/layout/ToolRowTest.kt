// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.KernIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.getBoundsInRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ToolRowTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var undone = 0

    @Test
    fun a_tool_that_cannot_work_is_not_drawn() {
        compose.setContent {
            KernTheme {
                ToolRow(
                    listOf(
                        listOf(Tool(KernIcons.Undo, "Undo", action = { undone++ }), Tool(KernIcons.Redo, "Redo", action = {}, enabled = false)),
                        listOf(Tool(KernIcons.Sort, "Sort", action = null)),
                    ),
                )
            }
        }
        compose.onNodeWithContentDescription("Undo").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Sort").assertDoesNotExist()
        assertEquals(1, undone)
        assertEquals(1, drawnTools(listOf(listOf(Tool(KernIcons.Sort, "Sort", null)), listOf(Tool(KernIcons.Undo, "Undo", {})))).size)
    }

    @Test
    fun in_the_side_strip_a_labelled_tool_shows_the_whole_label() {
        compose.setContent {
            KernTheme {
                ToolRow(
                    listOf(listOf(Tool(KernIcons.Plus, "Insert Column", action = {}, label = "Col"))),
                    Modifier.width(72.dp),
                    vertical = true,
                )
            }
        }
        val label = compose.onNodeWithText("Col", useUnmergedTree = true)
        label.assertIsDisplayed()
        val icon = compose.onNodeWithContentDescription("Insert Column", useUnmergedTree = true)
        assertTrue(icon.getBoundsInRoot().bottom <= label.getBoundsInRoot().top)
    }

    @Test
    fun the_buttons_beside_the_tabs_drop_their_labels_where_there_is_no_room() {
        var narrow by mutableStateOf(false)
        compose.setContent {
            KernTheme {
                BottomTabs(
                    TabSet(
                        listOf("Recent", "All Files"),
                        0,
                        {},
                        listOf(TabAction(KernIcons.Plus, "Create", {}), TabAction(KernIcons.Folder, "Open", {})),
                    ),
                    if (narrow) Modifier.width(240.dp) else Modifier.width(600.dp),
                )
            }
        }
        compose.onNodeWithText("Create").assertIsDisplayed()
        compose.onNodeWithContentDescription("Create").assertDoesNotExist()
        narrow = true
        compose.waitForIdle()
        compose.onNodeWithText("Create").assertDoesNotExist()
        compose.onNodeWithContentDescription("Create").assertIsDisplayed()
        compose.onNodeWithContentDescription("Open").assertIsDisplayed()
    }
}

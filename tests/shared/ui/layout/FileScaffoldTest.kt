// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.KernIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The shared layout: what a tap, a scroll, a screen reader, the keyboard and a turn do to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FileScaffoldTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var view: View
    private var finding by mutableStateOf(false)
    private var dirty by mutableStateOf(false)
    private var held by mutableStateOf(false)
    private var linkTaps = 0

    /** A page that is read, under bars a tap hides, with tools and tabs. */
    private fun show(reading: Boolean = true) {
        compose.setContent {
            view = LocalView.current
            KernTheme {
                val bars = if (reading) rememberHidingBars(held) else null
                FileScaffold(
                    topBar = { Text("Top bar", Modifier.height(48.dp)) },
                    picked = { Text("Picked row") },
                    tools = listOf(listOf(Tool(KernIcons.Undo, "Undo", action = {}, label = "Undo tool"))),
                    tabs = TabSet(listOf("Sheet one", "Sheet two"), 0, {}),
                    bars = bars,
                    dirty = dirty,
                    finding = finding,
                ) { padding ->
                    LazyColumn(
                        Modifier
                            .fillMaxSize()
                            .testTag(PAGE)
                            .then(if (bars != null) Modifier.onPageTap(bars::pageTapped) else Modifier),
                        contentPadding = padding,
                    ) {
                        item { Text("A link", Modifier.clickable { linkTaps++ }) }
                        items(200) { Text("Line $it", Modifier.height(32.dp)) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tapPage() {
        compose.onNodeWithTag(PAGE).performTouchInput {
            down(center)
            up()
        }
        compose.waitForIdle()
    }

    private fun barsUp() {
        compose.onNodeWithText("Top bar").assertIsDisplayed()
        compose.onNodeWithText("Undo tool").assertIsDisplayed()
        compose.onNodeWithText("Sheet one").assertIsDisplayed()
    }

    private fun barsGone() {
        compose.onNodeWithText("Top bar").assertDoesNotExist()
        compose.onNodeWithText("Undo tool").assertDoesNotExist()
        compose.onNodeWithText("Sheet one").assertDoesNotExist()
    }

    private fun imeOpen(height: Int) {
        compose.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                view,
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
                    .setVisible(WindowInsetsCompat.Type.ime(), height > 0)
                    .build(),
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun a_tap_on_the_page_hides_the_bars_and_the_next_brings_them_back() {
        show()
        barsUp()
        tapPage()
        barsGone()
        tapPage()
        barsUp()
    }

    @Test
    fun scrolling_never_moves_the_bars() {
        show()
        val top = compose.onNodeWithText("Top bar").getBoundsInRoot()
        val tabs = compose.onNodeWithText("Sheet one").getBoundsInRoot()
        compose.onNodeWithTag(PAGE).performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(top, compose.onNodeWithText("Top bar").getBoundsInRoot())
        assertEquals(tabs, compose.onNodeWithText("Sheet one").getBoundsInRoot())

        tapPage()
        compose.onNodeWithTag(PAGE).performTouchInput { swipeUp() }
        compose.waitForIdle()
        barsGone()
    }

    @Test
    fun a_tap_on_a_link_leaves_the_bars() {
        show()
        compose.onNodeWithText("A link").performClick()
        compose.waitForIdle()
        assertEquals(1, linkTaps)
        barsUp()

        tapPage()
        barsGone()
        compose.onNodeWithText("A link").performClick()
        compose.waitForIdle()
        assertEquals(2, linkTaps)
        barsGone()
    }

    @Test
    fun talkback_keeps_the_bars() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        show()
        tapPage()
        barsUp()
    }

    @Test
    fun the_bars_stay_while_the_reader_is_busy() {
        show()
        tapPage()
        barsGone()
        held = true
        compose.waitForIdle()
        barsUp()
        tapPage()
        barsUp()
        held = false
        compose.waitForIdle()
        barsUp()
    }

    @Test
    fun the_page_does_not_move_when_the_bars_leave() {
        show()
        val line = compose.onNodeWithText("Line 3").getBoundsInRoot()
        tapPage()
        assertEquals(line, compose.onNodeWithText("Line 3").getBoundsInRoot())
    }

    @Test
    fun unsaved_changes_show_a_line_while_bars_are_hidden() {
        dirty = true
        show()
        compose.onNodeWithTag(UNSAVED_LINE_TAG).assertDoesNotExist()
        tapPage()
        compose.onNodeWithTag(UNSAVED_LINE_TAG).assertIsDisplayed()
        assertEquals(0.dp, compose.onNodeWithTag(UNSAVED_LINE_TAG).getBoundsInRoot().top)
        dirty = false
        compose.waitForIdle()
        compose.onNodeWithTag(UNSAVED_LINE_TAG).assertDoesNotExist()
    }

    @Test
    fun with_animations_off_the_bars_go_at_once() {
        Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(PAGE).performTouchInput {
            down(center)
            up()
        }
        // A few frames for the tap to be taken up, far short of the slide.
        compose.mainClock.advanceTimeBy(FEW_FRAMES_MS)
        compose.onNodeWithText("Top bar").assertDoesNotExist()
    }

    @Test
    fun with_the_keyboard_open_the_tabs_step_aside_and_the_rows_above_ride_on_it() {
        show(reading = false)
        val before = compose.onNodeWithText("Undo tool").getBoundsInRoot()
        imeOpen(300)
        compose.onNodeWithText("Sheet one").assertDoesNotExist()
        compose.onNodeWithText("Picked row").assertIsDisplayed()
        val after = compose.onNodeWithText("Undo tool").getBoundsInRoot()
        assertTrue("$after is not above $before", after.bottom < before.bottom)
    }

    @Test
    fun while_typing_in_the_find_field_the_bottom_rows_step_aside() {
        finding = true
        show(reading = false)
        compose.onNodeWithText("Top bar").assertIsDisplayed()
        compose.onNodeWithText("Picked row").assertDoesNotExist()
        compose.onNodeWithText("Undo tool").assertDoesNotExist()
        compose.onNodeWithText("Sheet one").assertDoesNotExist()
    }

    @Test
    fun in_portrait_the_tools_sit_above_the_tabs_and_below_what_is_picked() {
        show(reading = false)
        val picked = compose.onNodeWithText("Picked row").getBoundsInRoot()
        val tool = compose.onNodeWithText("Undo tool").getBoundsInRoot()
        val tab = compose.onNodeWithText("Sheet one").getBoundsInRoot()
        assertTrue(picked.bottom <= tool.top)
        assertTrue(tool.bottom <= tab.top)
        compose.onNodeWithTag(SIDE_STRIP_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun in_landscape_tools_and_tabs_share_a_strip_on_the_right() {
        show(reading = false)
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        val page = compose.onNodeWithTag(PAGE).getBoundsInRoot()
        val picked = compose.onNodeWithText("Picked row").getBoundsInRoot()
        assertTrue(page.right <= strip.left)
        // The strip is narrow, so it shows a counter in place of the names.
        assertTrue(compose.onNodeWithText("1 / 2").getBoundsInRoot().left >= strip.left)
        compose.onNodeWithText("Sheet one").assertDoesNotExist()
        // What is picked stays under the file, not in the strip.
        assertTrue(picked.right <= strip.left)
        assertTrue(picked.top >= page.bottom)
    }

    private companion object {
        const val PAGE = "page"
        const val FEW_FRAMES_MS = 64L
    }
}

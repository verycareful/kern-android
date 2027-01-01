// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Each sheet for comments, SmartArt, charts, equations, ink and designs is shown with what the deck holds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class SlidesRichSheetsTest {

    private val temp = TemporaryFolder()

    @get:Rule(order = 0)
    val files = temp

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()

    @Test
    fun every_sheet_shows_its_contents() {
        val vm = SlidesEditorViewModel(
            app,
            { file: File, _: String? -> FakeSlidesDeck(file, listOf("Hello world")) },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(temp.newFile("talk.pptx")).toString())
        var slide by mutableStateOf<SlideSheet?>(null)
        var sheet by mutableStateOf<ObjectSheet?>(null)
        var ink by mutableStateOf(false)
        compose.setContent {
            KernTheme {
                SlideSheets(vm, slide, 0) { _, _ -> }
                ObjectSheets(vm, sheet, onSheet = {}, onPicture = {}, onModel = {}, onMedia = {})
                if (ink) InkSheet(vm.ink) {}
            }
        }
        fun shows(text: String) {
            compose.waitForIdle()
            assertTrue(text, compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty())
        }
        fun slideSheet(next: SlideSheet, text: String) {
            compose.runOnIdle { slide = next }
            shows(text)
            compose.runOnIdle { slide = null }
        }
        fun objectSheet(next: ObjectSheet, text: String) {
            compose.runOnIdle { sheet = next }
            shows(text)
            compose.runOnIdle { sheet = null }
        }
        slideSheet(SlideSheet.COMMENTS, app.getString(R.string.slides_no_comments))
        slideSheet(SlideSheet.MASTERS, "Title Slide")
        slideSheet(SlideSheet.THEMES, "Plain")
        slideSheet(SlideSheet.HEADER_FOOTER, app.getString(R.string.slides_hf_apply_all))
        objectSheet(ObjectSheet.SMARTART_INSERT, "Block list")
        compose.runOnIdle { vm.objects.insertDiagram("list") }
        objectSheet(ObjectSheet.SMARTART, "Two")
        objectSheet(ObjectSheet.CHART_INSERT, app.getString(R.string.slides_chart_funnel))
        compose.runOnIdle { vm.objects.insertChart("column", dev.kern.slidesbridge.ChartStacking.NONE) }
        objectSheet(ObjectSheet.CHART, app.getString(R.string.slides_chart_switch))
        objectSheet(ObjectSheet.CHART_DATA, "North")
        compose.runOnIdle { vm.equations.open() }
        objectSheet(ObjectSheet.EQUATION, app.getString(R.string.slides_equation_text))
        compose.runOnIdle { ink = true }
        shows(app.getString(R.string.slides_draw_width))
    }

    @Test
    fun a_screen_reader_hears_each_chart_cell_by_its_name_and_each_colour_by_its_own() {
        val vm = SlidesEditorViewModel(
            app,
            { file: File, _: String? -> FakeSlidesDeck(file, listOf("Hello world")) },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(temp.newFile("talk.pptx")).toString())
        var sheet by mutableStateOf<ObjectSheet?>(null)
        compose.setContent {
            KernTheme {
                ObjectSheets(vm, sheet, onSheet = {}, onPicture = {}, onModel = {}, onMedia = {})
                Swatches {}
            }
        }
        compose.onNodeWithContentDescription(app.getString(R.string.slides_colour_black)).assertExists()
        compose.onNodeWithContentDescription(app.getString(R.string.slides_colour_brown)).assertExists()
        compose.runOnIdle { vm.objects.insertChart("column", dev.kern.slidesbridge.ChartStacking.NONE) }
        compose.runOnIdle { sheet = ObjectSheet.CHART_DATA }
        compose.waitForIdle()
        // An empty cell is found by its name alone, a filled one by its name and what it holds.
        compose.onNodeWithContentDescription("A1").assertExists()
        compose.onNodeWithContentDescription("B2, 4").assertExists()
    }
}

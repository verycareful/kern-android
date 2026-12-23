// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pdf

import android.net.Uri
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import dev.kern.R
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.layout.SIDE_STRIP_TAG
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Where the tools and pages of a PDF sit, and what a tap on a page does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp", shadows = [FakePdfRenderer::class, FakePdfPage::class])
class PdfEditorLayoutTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var file: File
    private lateinit var vm: PdfEditorViewModel

    @Before
    fun makeFile() {
        file = File(Environment.getExternalStorageDirectory(), "layout.pdf")
        // The pages are FakePdfRenderer's; the file only has to be there.
        file.writeText("%PDF-1.7")
    }

    @After
    fun removeFile() {
        file.delete()
    }

    private fun show() {
        vm = PdfEditorViewModel(app)
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme { PdfEditorScreen(Uri.fromFile(file).toString(), onOpenCopy = {}, vm = vm) }
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            !vm.loading
        }
        compose.waitForIdle()
        check(vm.error == null) { "not opened: ${vm.error}" }
    }

    private fun text(id: Int) = app.getString(id)

    private fun node(id: Int) = compose.onNodeWithContentDescription(text(id))

    private fun pageCounter() = app.getString(R.string.pdf_page_indicator, 1, vm.pageCount)

    @Test
    fun in_portrait_the_tools_sit_above_the_page_row_at_the_bottom() {
        show()
        assertEquals(FakePdfRenderer.PAGES, vm.pageCount)
        val root = compose.onRoot().getBoundsInRoot()
        val draw = node(R.string.pdf_action_draw).getBoundsInRoot()
        val page = compose.onNodeWithText(pageCounter()).getBoundsInRoot()
        assertTrue("$draw is not above $page", draw.bottom <= page.top)
        assertTrue("$page is not at the bottom of $root", root.bottom - page.bottom < Dp(16f))
        node(R.string.find_open).assertIsDisplayed()
        node(R.string.pdf_next_page).assertIsDisplayed()
        node(R.string.pdf_previous_page).assertIsDisplayed()
        compose.onNodeWithTag(SIDE_STRIP_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun in_landscape_the_tools_and_page_counter_share_the_strip() {
        show()
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        assertTrue(node(R.string.pdf_action_draw).getBoundsInRoot().left >= strip.left)
        val counter = compose.onNodeWithText(app.getString(R.string.tabs_counter, 1, vm.pageCount))
        assertTrue(counter.getBoundsInRoot().left >= strip.left)
    }

    @Test
    fun a_tap_on_a_page_hides_the_bars_and_the_next_brings_them_back() {
        show()
        tapPage()
        node(R.string.pdf_action_draw).assertDoesNotExist()
        compose.onNodeWithText(pageCounter()).assertDoesNotExist()
        tapPage()
        node(R.string.pdf_action_draw).assertIsDisplayed()
    }

    private fun tapPage() {
        compose.onRoot().performTouchInput {
            down(center)
            up()
        }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @Test
    fun drawing_opens_the_pen_above_the_tools_with_done_among_them_and_keeps_the_bars() {
        show()
        node(R.string.pdf_action_draw).performClick()
        compose.waitForIdle()
        val width = compose.onNodeWithText(text(InkWidth.Thin.labelRes)).getBoundsInRoot()
        val tool = node(R.string.pdf_action_draw).getBoundsInRoot()
        val done = compose.onNodeWithText(text(R.string.pdf_annotate_done)).getBoundsInRoot()
        assertTrue("$width is not above $tool", width.bottom <= tool.top)
        assertEquals(tool.top.value, done.top.value, 4f)
        tapPage()
        node(R.string.pdf_action_draw).assertIsDisplayed()
    }

    @Test
    fun a_compacted_copy_is_saved_from_behind_the_name() {
        show()
        compose.onNodeWithContentDescription("Actions").assertDoesNotExist()
        compose.onNodeWithText("layout.pdf").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.pdf_action_save_compacted)).performSemanticsAction(SemanticsActions.OnClick)
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}

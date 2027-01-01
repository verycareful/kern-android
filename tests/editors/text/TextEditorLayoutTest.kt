// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import dev.kern.R
import dev.kern.editors.markdown.MarkdownPage
import dev.kern.shared.DocumentFormat
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.layout.SIDE_STRIP_TAG
import dev.kern.shared.ui.layout.UNSAVED_LINE_TAG
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Where the switch and the tools of Markdown and text sit, and what a tap does to the preview. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class TextEditorLayoutTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()
    private var file: File? = null
    private lateinit var vm: TextEditorViewModel

    @After
    fun removeFile() {
        file?.delete()
    }

    private fun show(name: String, format: DocumentFormat) {
        val written = File(Environment.getExternalStorageDirectory(), name).apply { writeText("# Heading\n\nwords\n") }
        file = written
        vm = TextEditorViewModel(app)
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme { TextEditorScreen(Uri.fromFile(written).toString(), format, vm) }
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            !vm.loading
        }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            !vm.markdown || vm.preview != null
        }
        compose.waitForIdle()
    }

    /** A Markdown file opens on its preview; this turns to the editor. */
    private fun edit() {
        compose.runOnIdle { vm.showEditor() }
        compose.waitForIdle()
    }

    private fun text(id: Int) = app.getString(id)

    private fun node(id: Int) = compose.onNodeWithContentDescription(text(id))

    private fun assertAtBottom(id: Int) {
        val root = compose.onRoot().getBoundsInRoot()
        val bounds = node(id).getBoundsInRoot()
        assertTrue("$bounds is not at the bottom of $root", root.bottom - bounds.bottom < Dp(16f))
    }

    private fun preview() {
        node(R.string.text_mode_preview).performClick()
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            vm.preview != null
        }
        compose.waitForIdle()
    }

    private fun webView(): WebView {
        fun find(view: View): WebView? = view as? WebView
            ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return requireNotNull(find(compose.activity.window.decorView)) { "no WebView" }
    }

    /** What the preview page posts, as its script does it. */
    private fun post(json: String) {
        val host = shadowOf(webView()).getJavascriptInterface(MarkdownPage.HOST_NAME)
        host.javaClass.getDeclaredMethod("post", String::class.java).apply { isAccessible = true }.invoke(host, json)
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    @Test
    fun markdown_has_the_preview_switch_in_the_top_bar_and_its_tools_at_the_bottom() {
        show("notes.md", DocumentFormat.MARKDOWN)
        edit()
        val find = node(R.string.find_open).getBoundsInRoot()
        val switch = node(R.string.text_mode_preview).getBoundsInRoot()
        assertEquals(find.top, switch.top)
        assertTrue(switch.right <= find.left)
        node(R.string.text_mode_edit).assertDoesNotExist()
        assertAtBottom(R.string.fmt_bold)
    }

    @Test
    fun a_markdown_preview_has_nothing_at_the_bottom_and_a_pen_back_to_editing() {
        show("notes.md", DocumentFormat.MARKDOWN)
        edit()
        preview()
        node(R.string.fmt_bold).assertDoesNotExist()
        node(R.string.common_undo).assertDoesNotExist()
        node(R.string.text_mode_preview).assertDoesNotExist()
        node(R.string.text_mode_edit).performClick()
        compose.waitForIdle()
        assertAtBottom(R.string.fmt_bold)
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun markdown_in_landscape_has_its_tools_in_the_strip() {
        show("notes.md", DocumentFormat.MARKDOWN)
        edit()
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        assertTrue(node(R.string.fmt_bold).getBoundsInRoot().left >= strip.left)
        node(R.string.text_mode_preview).assertIsDisplayed()
    }

    @Test
    fun plain_text_has_undo_and_redo_at_the_bottom_and_no_switch() {
        show("notes.txt", DocumentFormat.TEXT)
        assertAtBottom(R.string.common_undo)
        assertAtBottom(R.string.common_redo)
        node(R.string.text_mode_preview).assertDoesNotExist()
        node(R.string.fmt_bold).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun plain_text_in_landscape_has_undo_and_redo_in_the_strip() {
        show("notes.txt", DocumentFormat.TEXT)
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        assertTrue(node(R.string.common_undo).getBoundsInRoot().left >= strip.left)
    }

    @Test
    fun a_tap_on_the_preview_hides_the_bars_and_unsaved_changes_show_a_line() {
        show("notes.md", DocumentFormat.MARKDOWN)
        edit()
        compose.runOnIdle { vm.edit(0, 0, "x", TextRange(1), typed = true) }
        preview()
        post("""{"type":"tap"}""")
        node(R.string.text_mode_edit).assertDoesNotExist()
        compose.onNodeWithTag(UNSAVED_LINE_TAG).assertIsDisplayed()
        post("""{"type":"tap"}""")
        node(R.string.text_mode_edit).assertIsDisplayed()
        compose.onNodeWithTag(UNSAVED_LINE_TAG).assertDoesNotExist()
    }

    @Test
    fun selected_text_in_the_preview_brings_the_bars_back_and_keeps_them() {
        show("notes.md", DocumentFormat.MARKDOWN)
        post("""{"type":"tap"}""")
        node(R.string.text_mode_edit).assertDoesNotExist()
        post("""{"type":"selection","selected":true}""")
        node(R.string.text_mode_edit).assertIsDisplayed()
        post("""{"type":"tap"}""")
        node(R.string.text_mode_edit).assertIsDisplayed()
    }

    @Test
    fun editing_keeps_the_bars() {
        show("notes.md", DocumentFormat.MARKDOWN)
        post("""{"type":"tap"}""")
        edit()
        node(R.string.text_mode_preview).assertIsDisplayed()
        assertAtBottom(R.string.fmt_bold)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

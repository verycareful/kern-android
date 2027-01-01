// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.epub

import org.junit.Assert.assertNull
import dev.kern.epubbridge.Run
import androidx.compose.ui.test.performFirstLinkClick
import android.app.Application
import android.net.Uri
import android.os.Environment
import android.os.Looper
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.layout.SIDE_STRIP_TAG
import java.io.File
import dev.kern.epubbridge.Block
import dev.kern.epubbridge.BlockKind
import org.junit.After
import org.junit.Assert.assertTrue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** How a book opens, where its chapter row sits, and what a tap does while it is read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class EpubEditorLayoutTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var file: File
    private lateinit var vm: EpubEditorViewModel
    private lateinit var book: FakeBook

    @Before
    fun makeFile() {
        file = File(Environment.getExternalStorageDirectory(), "layout.epub")
        file.writeText("book")
    }

    @After
    fun removeFile() {
        file.delete()
    }

    private fun show(
        vararg chapters: Pair<String, List<Block>> =
            arrayOf(chapterOf("One", "The first paragraph.", "The second."), chapterOf("Two", "More.")),
    ) {
        vm = EpubEditorViewModel(
            app,
            { working ->
                FakeBook(working, chapters.toList()).also { book = it }
            },
            Dispatchers.Unconfined,
        )
        compose.setContent { KernTheme { EpubEditorScreen(Uri.fromFile(file).toString(), vm) } }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            !vm.loading
        }
        compose.waitForIdle()
        check(vm.error == null) { "not opened: ${vm.error}" }
    }

    private fun text(id: Int) = app.getString(id)

    private fun node(id: Int) = compose.onNodeWithContentDescription(text(id))

    private fun counter() = app.getString(R.string.epub_counter, 1, vm.chapterCount)

    private fun fields() = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size

    /** A tap in the room beside the chapter card, where nothing takes it. */
    private fun tapPage() {
        // A selection's handles are windows of their own, after the screen's.
        compose.onAllNodes(isRoot()).onFirst().performTouchInput {
            down(centerLeft.copy(x = 4f))
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun a_book_opens_for_reading_with_the_pen_in_the_top_bar_and_chapters_at_the_bottom() {
        show()
        assertTrue(fields() == 0)
        node(R.string.text_mode_edit).assertIsDisplayed()
        node(R.string.find_open).assertIsDisplayed()
        val root = compose.onRoot().getBoundsInRoot()
        val row = compose.onNodeWithText(counter()).getBoundsInRoot()
        assertTrue("$row is not at the bottom of $root", root.bottom - row.bottom < Dp(16f))
        node(R.string.epub_toc).assertIsDisplayed()
        node(R.string.epub_next_chapter).assertIsDisplayed()
        compose.onNodeWithTag(SIDE_STRIP_TAG).assertDoesNotExist()
    }

    @Test
    fun a_web_link_in_a_book_asks_before_it_opens() {
        show("One" to listOf(Block(BlockKind.PARAGRAPH, "the site", listOf(Run("the site", link = "https://example.org/page")))))
        compose.onNodeWithText("the site").performFirstLinkClick()
        compose.waitForIdle()
        compose.onNodeWithText(app.getString(R.string.open_link_title)).assertIsDisplayed()
        compose.onNodeWithText("https://example.org/page").assertIsDisplayed()
        assertNull(shadowOf(app as Application).nextStartedActivity)
    }

    @Test
    fun a_screen_reader_can_move_by_the_books_headings() {
        show("One" to listOf(Block(BlockKind.HEADING, "Opening", level = 1), Block(BlockKind.PARAGRAPH, "The second.")))
        compose.onAllNodes(hasText("Opening") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertCountEquals(1)
        compose.onAllNodes(hasText("The second.") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertCountEquals(0)
    }

    @Test
    fun enter_and_backspace_split_and_join_blocks_while_editing() {
        show()
        node(R.string.text_mode_edit).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The second.").performTextInputSelection(TextRange(4))
        compose.onNodeWithText("The second.").performTextInput("\n")
        compose.waitForIdle()
        assertEquals(listOf("The first paragraph.", "The ", "second."), vm.currentBlocks.map { it.text })
        // The caret went to the start of the new block.
        compose.onNodeWithText("second.").assertIsFocused()
        compose.onNodeWithText("second.").performKeyInput { pressKey(Key.Backspace) }
        compose.waitForIdle()
        assertEquals(listOf("The first paragraph.", "The second."), vm.currentBlocks.map { it.text })
    }

    @Test
    fun the_format_tools_stand_with_the_field_only_while_editing() {
        show()
        node(R.string.fmt_bold).assertDoesNotExist()
        node(R.string.text_mode_edit).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The second.").performTextInputSelection(TextRange(0, 3))
        compose.waitForIdle()
        node(R.string.fmt_bold).performClick()
        compose.waitForIdle()
        assertEquals(true, vm.currentBlocks[1].runs.first().bold)
    }

    @Test
    fun the_pen_starts_editing_and_the_eye_goes_back_to_reading() {
        show()
        node(R.string.text_mode_edit).performClick()
        compose.waitForIdle()
        assertTrue(fields() > 0)
        node(R.string.text_mode_preview).performClick()
        compose.waitForIdle()
        assertTrue(fields() == 0)
    }

    @Test
    fun a_tap_on_the_page_hides_the_bars_while_reading_and_leaves_them_while_editing() {
        show()
        tapPage()
        node(R.string.text_mode_edit).assertDoesNotExist()
        compose.onNodeWithText(counter()).assertDoesNotExist()
        tapPage()
        node(R.string.text_mode_edit).performClick()
        compose.waitForIdle()
        tapPage()
        node(R.string.text_mode_preview).assertIsDisplayed()
        compose.onNodeWithText(counter()).assertIsDisplayed()
    }

    // Android 8.1: from 9 a selection draws a magnifier, whose window Robolectric cannot make.
    @Test
    @Config(sdk = [27])
    fun selected_text_keeps_the_bars() {
        show()
        tapPage()
        val first = vm.currentBlocks.first().text
        compose.onNodeWithText(first).performTouchInput { longClick(center) }
        compose.waitForIdle()
        node(R.string.text_mode_edit).assertIsDisplayed()
        // The next tap drops the selection and leaves the bars; the one after hides them.
        tapPage()
        node(R.string.text_mode_edit).assertIsDisplayed()
        tapPage()
        node(R.string.text_mode_edit).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun in_landscape_the_chapter_arrows_and_counter_stand_in_the_strip() {
        show()
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        for (id in listOf(R.string.epub_toc, R.string.epub_prev_chapter, R.string.epub_next_chapter)) {
            assertTrue(node(id).getBoundsInRoot().left >= strip.left)
        }
        val counted = compose.onNodeWithText(app.getString(R.string.tabs_counter, 1, vm.chapterCount))
        assertTrue(counted.getBoundsInRoot().left >= strip.left)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

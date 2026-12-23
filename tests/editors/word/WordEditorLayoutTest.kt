// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.word

import android.net.Uri
import android.os.Environment
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import dev.kern.R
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

/** Where the tools of a Word document sit, and how its table editor fills its box. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class WordEditorLayoutTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var file: File

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun makeFile() {
        file = File(Environment.getExternalStorageDirectory(), "layout.docx")
        file.writeBytes(
            docx(
                para("Words") + "<w:tbl><w:tblPr/><w:tblGrid><w:gridCol w:w=\"4320\"/><w:gridCol w:w=\"4320\"/></w:tblGrid>" +
                    "<w:tr>${cell(para("left"))}${cell(para("right"))}</w:tr></w:tbl>",
            ),
        )
    }

    @After
    fun removeFile() {
        file.delete()
    }

    private fun show() {
        val vm = WordEditorViewModel(app)
        compose.setContent { KernTheme { WordEditorScreen(Uri.fromFile(file).toString(), vm) } }
        compose.waitUntil(TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            !vm.loading
        }
        compose.waitForIdle()
    }

    private fun bounds(id: Int) = compose.onNodeWithContentDescription(app.getString(id)).getBoundsInRoot()

    @Test
    fun in_portrait_the_tools_take_the_bottom_edge() {
        show()
        val root = compose.onRoot().getBoundsInRoot()
        val bold = bounds(R.string.fmt_bold)
        assertTrue("$bold is not at the bottom of $root", root.bottom - bold.bottom < BOTTOM_REACH)
        compose.onNodeWithTag(SIDE_STRIP_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription(app.getString(R.string.find_open)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land")
    fun in_landscape_the_tools_stand_in_the_strip() {
        show()
        val strip = compose.onNodeWithTag(SIDE_STRIP_TAG).getBoundsInRoot()
        assertTrue(bounds(R.string.fmt_bold).left >= strip.left)
    }

    @Test
    fun a_two_column_table_fills_the_box() {
        show()
        compose.onNodeWithContentDescription(app.getString(R.string.word_table_edit)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        val box = compose.onNodeWithTag(TABLE_MATRIX_TAG).getBoundsInRoot()
        // The field above the grid holds the chosen cell's text too.
        fun cell(text: String) = compose.onNode(hasText(text) and hasClickAction() and !hasSetTextAction()).getBoundsInRoot()
        val left = cell("left")
        val right = cell("right")
        assertEquals(box.left.value, left.left.value, ROUNDING)
        assertEquals(box.right.value, right.right.value, ROUNDING)
        assertEquals((left.right - left.left).value, (right.right - right.left).value, ROUNDING)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val ROUNDING = 2f
        val BOTTOM_REACH = androidx.compose.ui.unit.Dp(16f)
    }
}

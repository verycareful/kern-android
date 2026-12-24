// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pdf

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import dev.kern.R
import dev.kern.pdfbridge.PdfPageFont
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The font and size of new text on a PDF page are chosen from a sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfNewTextChoicesTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()

    private fun show(content: @Composable () -> Unit) {
        val settings = KernSettings.create(app)
        compose.setContent { CompositionLocalProvider(LocalKernSettings provides settings) { KernTheme { content() } } }
        compose.waitForIdle()
    }

    private fun size(points: Int) = app.getString(R.string.fmt_font_size_pt, points)

    private fun font(name: String) = PdfPageFont(name, embedded = true, size = 11.0, colour = null, blocks = emptyList(), chars = 1, nearest = false)

    private fun sheet() = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, SHEET_PANE))

    @Test
    fun the_sizes_open_as_a_sheet() {
        var chosen: Double? = null
        show { SizeChip(12.0) { chosen = it } }
        compose.onNodeWithText(size(12)).performClick()
        sheet().assertExists()
        compose.onNodeWithText(size(24)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(24.0, chosen!!, 0.0)
        sheet().assertDoesNotExist()
    }

    @Test
    fun the_fonts_open_as_a_sheet() {
        val body = font("Outfit")
        val heading = font("Courier")
        var chosen: PdfPageFont? = null
        show { FontChip(listOf(body, heading), body) { chosen = it } }
        compose.onNodeWithText("Outfit").performClick()
        sheet().assertExists()
        compose.onNodeWithText(app.getString(R.string.pdf_font_and_size, "Courier", size(11))).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(heading, chosen)
        sheet().assertDoesNotExist()
    }

    private companion object {
        /** What Material 3 names the pane of a bottom sheet in English. */
        const val SHEET_PANE = "Bottom Sheet"
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.print.PrintAttributes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.slidesbridge.Paper
import dev.kern.slidesbridge.PdfOptions
import dev.kern.slidesbridge.PrintLayout
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The choices of an export, and the paper a print dialog names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rGB-w400dp-h2000dp")
class SlideExportSheetTest {

    @get:Rule(order = 0)
    val temp = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var vm: SlidesEditorViewModel
    private var chosen: ExportChoice? = null

    private fun label(id: Int) = app.getString(id)

    private fun press(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun range(text: String) {
        compose.onNodeWithTag(EXPORT_RANGE_TAG).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun export() {
        compose.onAllNodesWithText(label(R.string.slides_export)).onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Before
    fun open() {
        val document = temp.newFile("talk.pptx")
        vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, listOf("One", "Two", "Three")) },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        compose.setContent { KernTheme { ExportSheet(vm, onChosen = { chosen = it }, onDismiss = {}) } }
        compose.waitForIdle()
    }

    @Test
    fun handouts_of_a_range_are_chosen_with_their_paper_and_frames() {
        press(label(R.string.slides_print_handouts))
        press("4")
        press(label(R.string.page_letter))
        press(label(R.string.slides_print_frames))
        range("2-3")
        export()
        assertEquals(
            ExportChoice.Pdf(
                PdfOptions(PrintLayout.HANDOUTS, perPage = 4, slides = listOf(257, 258), frames = true, paper = Paper.LETTER),
            ),
            chosen,
        )
    }

    @Test
    fun a_picture_starts_as_the_slide_shown_and_a_wrong_range_cannot_be_exported() {
        press(label(R.string.slides_export_png))
        export()
        assertEquals(ExportChoice.Pictures(listOf(256), PictureKind.PNG, 1920), chosen)
        range("4")
        compose.onNodeWithText(label(R.string.slides_export_range_wrong)).assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithText(label(R.string.slides_export)).fetchSemanticsNodes().size)
    }

    @Test
    fun the_paper_of_the_print_dialog_picks_the_engine_paper() {
        assertEquals(Paper.A4, paperOf(PrintAttributes.MediaSize.ISO_A4))
        assertEquals(Paper.A4, paperOf(PrintAttributes.MediaSize.ISO_A4.asLandscape()))
        assertEquals(Paper.LETTER, paperOf(PrintAttributes.MediaSize.NA_LETTER.asLandscape()))
        assertEquals(Paper.LETTER, paperOf(PrintAttributes.MediaSize.NA_LEGAL))
        assertEquals(Paper.A4, paperOf(null))
    }
}

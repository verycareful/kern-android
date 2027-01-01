// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import dev.kern.editors.epub.BookChoice
import dev.kern.editors.pdf.PageSizeChoice
import dev.kern.editors.pptx.DeckChoice
import dev.kern.shared.theme.KernTheme
import dev.kern.slidesbridge.DeckTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class CreateSheetTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var folder: File
    private var created: NewFileResult.Created? = null

    @Before
    fun makeFolder() {
        folder = File("build/tmp/create-sheet-test").absoluteFile.apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeFolder() {
        folder.deleteRecursively()
    }

    /** Presses through the node's own action: under Robolectric a touch does not reach a sheet's window. */
    private fun SemanticsNodeInteraction.press() = performSemanticsAction(SemanticsActions.OnClick)

    private var chosen: NewFileChoice? = null

    private fun show(themes: List<DeckTheme> = emptyList(), canMakePdf: Boolean = false, canMakeBook: Boolean = false) {
        compose.setContent {
            KernTheme {
                CreateSheet(
                    folders = listOf(CreateFolder(folder, "Documents")),
                    create = { kind, directory, typed, choice ->
                        chosen = choice
                        val made = when (choice) {
                            is DeckChoice -> "deck"
                            is PageSizeChoice -> "pdf"
                            is BookChoice -> "book"
                            else -> null
                        }
                        NewFile.create(kind, directory, typed, { ByteArray(0) }, made?.let { { it.toByteArray() } })
                    },
                    onCreated = { created = it },
                    onDismiss = {},
                    deckThemes = { themes },
                    canMakePdf = canMakePdf,
                    canMakeBook = canMakeBook,
                )
            }
        }
    }

    private fun theme(name: String, dark: Boolean) = DeckTheme(name, dark, List(12) { "112233" }, listOf("Arial", "Arial"))

    @Test
    fun create_refuses_a_taken_name_and_keeps_what_was_typed() {
        val there = File(folder, "plan.md").apply { writeText("old plan") }
        show()
        compose.onNodeWithText("Markdown").press()
        compose.onNodeWithTag(CREATE_NAME_TAG).performTextReplacement("plan")
        compose.onNodeWithText("Create").press()

        compose.onNodeWithText("That name is taken. Type another one.").assertIsDisplayed()
        compose.onNodeWithTag(CREATE_NAME_TAG).assertTextContains("plan")
        assertNull(created)
        assertEquals("old plan", there.readText())

        compose.onNodeWithTag(CREATE_NAME_TAG).performTextReplacement("plan two")
        compose.onNodeWithText("Create").press()
        compose.waitForIdle()
        assertEquals("plan two.md", created!!.file.name)
    }

    @Test
    fun a_presentation_is_made_in_the_theme_and_size_chosen() {
        show(listOf(theme("Plain", false), theme("Ink", true)))
        compose.onNodeWithText("PowerPoint").press()
        compose.onNodeWithContentDescription("Ink").press()
        compose.onNodeWithText("Standard (4:3)").press()
        compose.onNodeWithTag(CREATE_NAME_TAG).performTextReplacement("talk")
        compose.onNodeWithText("Create").performScrollTo().press()
        compose.waitForIdle()
        assertEquals(DeckChoice("Ink", 720f, 540f), chosen)
        assertEquals("talk.pptx", created!!.file.name)
        assertEquals("deck", created!!.file.readText())
    }

    @Test
    fun a_pdf_is_made_in_the_page_size_chosen() {
        show(canMakePdf = true)
        compose.onNodeWithText("PDF").performScrollTo().press()
        compose.onNodeWithText("A5").press()
        compose.onNodeWithTag(CREATE_NAME_TAG).performTextReplacement("sheet")
        compose.onNodeWithText("Create").performScrollTo().press()
        compose.waitForIdle()
        assertEquals(PageSizeChoice.A5, chosen)
        assertEquals("sheet.pdf", created!!.file.name)
    }

    @Test
    @Config(qualifiers = "+en-rUS")
    fun letter_is_offered_first_where_it_is_the_everyday_paper() {
        show(canMakePdf = true)
        compose.onNodeWithText("PDF").performScrollTo().press()
        compose.onNodeWithText("Create").performScrollTo().press()
        compose.waitForIdle()
        assertEquals(PageSizeChoice.LETTER, chosen)
    }

    @Test
    fun a_book_is_made_with_the_title_author_and_language_given() {
        show(canMakeBook = true)
        compose.onNodeWithText("EPUB").performScrollTo().press()
        compose.onNodeWithTag(CREATE_NAME_TAG).performTextReplacement("novel")
        compose.onNodeWithText("Author").performTextReplacement("A. Writer")
        compose.onNodeWithText("Language").performTextReplacement("fr")
        compose.onNodeWithText("Create").performScrollTo().press()
        compose.waitForIdle()
        // With no title typed the file's name is the title.
        assertEquals(BookChoice("novel", "A. Writer", "fr"), chosen)
        assertEquals("novel.epub", created!!.file.name)
    }

    @Test
    fun the_kinds_offered_are_those_that_work() {
        show()
        for (kind in listOf("Markdown", "Text or Code", "CSV", "Word", "Excel")) {
            compose.onNodeWithText(kind).assertIsDisplayed()
        }
        for (kind in listOf("PowerPoint", "PDF", "EPUB")) {
            compose.onNodeWithText(kind).assertDoesNotExist()
        }
    }
}

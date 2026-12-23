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
import dev.kern.shared.theme.KernTheme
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

    private fun show() {
        compose.setContent {
            KernTheme {
                CreateSheet(
                    folders = listOf(CreateFolder(folder, "Documents")),
                    create = { kind, directory, typed -> NewFile.create(kind, directory, typed) { ByteArray(0) } },
                    onCreated = { created = it },
                    onDismiss = {},
                )
            }
        }
    }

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

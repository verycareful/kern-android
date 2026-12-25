// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.browser

import android.Manifest
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsActions
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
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

/** The bottom edge of the file list. API 26, where a plain permission gives access. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26], qualifiers = "w400dp-h900dp")
class FileBrowserScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var documents: File

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        documents = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply {
            deleteRecursively()
            File(this, "Notes").mkdirs()
        }
    }

    @After
    fun tearDown() {
        documents.deleteRecursively()
    }

    /** Presses through the node's own action: under Robolectric a touch does not reach a sheet's window. */
    private fun SemanticsNodeInteraction.press() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(oldOfficeRefused: Boolean = false) {
        val settings = KernSettings.create(app)
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides settings) {
                KernTheme { FileBrowserScreen(onOpenDocument = { _, _ -> }, oldOfficeRefused = oldOfficeRefused) }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun recent_and_all_files_sit_at_the_bottom_with_create_and_open() {
        show()
        val search = compose.onNodeWithText("Search Documents & Downloads").getBoundsInRoot()
        for (label in listOf("Recent", "All Files", "Create", "Open")) {
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        val recent = compose.onNodeWithText("Recent").getBoundsInRoot()
        val create = compose.onNodeWithText("Create").getBoundsInRoot()
        assertTrue(recent.top > search.bottom)
        assertEquals((recent.top + recent.bottom) / 2, (create.top + create.bottom) / 2)
        compose.onNodeWithText("All Files").press()
        compose.onNodeWithText("All Files").assertIsSelected()
    }

    @Test
    fun a_refused_old_office_file_is_said_on_the_list() {
        show(oldOfficeRefused = true)
        compose.onNodeWithText("Kern can\u2019t open the older .doc, .xls and .ppt formats").assertIsDisplayed()
    }

    @Test
    fun create_offers_its_kinds() {
        show()
        compose.onNodeWithText("Create").press()
        compose.onNodeWithText("Create a File").assertIsDisplayed()
        compose.onNodeWithText("Markdown").press()
        compose.onNodeWithText("New Markdown File").assertIsDisplayed()
        compose.onNodeWithText("Documents").assertIsDisplayed()
    }

    @Test
    fun the_folders_offered_are_documents_first_then_the_folders_in_it() {
        val labels = FileScanner.folders(scanDocuments = true, scanDownloads = true).map { it.label }
        assertEquals(listOf("Documents", "Documents/Notes"), labels.take(2))
        assertEquals("Download", labels[2])
        assertTrue(FileScanner.folders(scanDocuments = false, scanDownloads = false).isEmpty())
    }
}

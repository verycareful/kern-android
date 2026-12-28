// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.ui.layout

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.semantics.SemanticsActions
import dev.kern.i18n.UiText
import dev.kern.shared.theme.KernTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The top bar of a file and the sheet behind its name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class FileTopBarTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var dirty by mutableStateOf(false)
    private var saveAsNew = false
    private val asked = mutableListOf<String>()
    private var saves = 0
    private var saveFails = false
    private lateinit var file: File

    @Before
    fun makeFile() {
        file = File(Environment.getExternalStorageDirectory(), "plan.txt").apply { writeText("plan") }
    }

    @After
    fun removeFile() {
        file.delete()
    }

    /** Presses through the node's own action: under Robolectric a touch does not reach a sheet's window. */
    private fun SemanticsNodeInteraction.press() = performSemanticsAction(SemanticsActions.OnClick)

    /** Stands in for the system's file picker, noting the name it was asked to offer. */
    private val picker = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            asked += input as String
        }
    }

    private fun show() {
        compose.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner {
                    override val activityResultRegistry = picker
                },
            ) {
            KernTheme {
                val actions = rememberFileActions(
                    snackbar = SnackbarHostState(),
                    name = file.name,
                    file = Uri.fromFile(file),
                    dirty = dirty,
                    exportMimeType = "text/plain",
                    exportFileName = file.name,
                    onSave = { done -> saves++; done(!saveFails, null as UiText?) },
                    onExportToUri = { _, _ -> },
                    saveAsNew = saveAsNew,
                )
                FileTopBar(
                    file.name, dirty, Color.Red, onBack = {}, onName = actions.openSheet, onSave = actions.save,
                    canSave = dirty || saveAsNew,
                )
            }
            }
        }
    }

    @Test
    fun save_is_greyed_until_there_is_something_to_save() {
        show()
        compose.onNodeWithText("Saved").assertIsDisplayed()
        compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
        dirty = true
        compose.onNodeWithText("● Unsaved changes").assertIsDisplayed()
        compose.onNodeWithContentDescription("Save").assertIsEnabled().press()
        compose.waitForIdle()
        assertEquals(1, saves)
    }

    @Test
    fun a_file_that_is_never_written_saves_as_a_new_one_even_unchanged() {
        saveAsNew = true
        show()
        compose.onNodeWithContentDescription("Save").assertIsEnabled().press()
        compose.waitForIdle()
        assertEquals(listOf(file.name), asked)
        assertEquals(0, saves)
    }

    @Test
    fun a_save_that_fails_says_why() {
        saveFails = true
        dirty = true
        show()
        compose.onNodeWithContentDescription("Save").press()
        compose.onNodeWithText("This file is read-only. Use Save As to save a copy.").assertIsDisplayed()
    }

    @Test
    fun a_tap_on_the_name_opens_save_as_sharing_and_info_even_with_nothing_to_save() {
        show()
        compose.onNodeWithText("Save As").assertDoesNotExist()
        compose.onNodeWithText(file.name).press()
        compose.onNodeWithText("Save As").assertIsDisplayed()
        compose.onNodeWithText("Share a Copy").assertIsDisplayed()
        compose.onNodeWithText("File Info").assertIsDisplayed()
        compose.onNodeWithText("Without the unsaved changes").assertDoesNotExist()
    }

    @Test
    fun sharing_hands_the_file_to_another_app_and_says_unsaved_edits_are_not_in_it() {
        dirty = true
        show()
        compose.onNodeWithText(file.name).press()
        compose.onNodeWithText("Without the unsaved changes").assertIsDisplayed()
        compose.onNodeWithText("Share a Copy").press()
        compose.waitForIdle()
        val chooser = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("content", send.clipData!!.getItemAt(0).uri.scheme)
    }

    @Test
    fun file_info_shows_the_size_and_place() {
        show()
        compose.onNodeWithText(file.name).press()
        compose.onNodeWithText("File Info").press()
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("Size")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Location").assertIsDisplayed()
        compose.onNodeWithText(file.parent!!).assertIsDisplayed()
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Export in the name sheet asks the system where to put the file, and writes it there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h2000dp")
class SlidesExportScreenTest {

    @get:Rule(order = 0)
    val temp = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()

    private fun label(id: Int) = app.getString(id)

    private fun press(text: String) {
        compose.onAllNodesWithText(text).onLast().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test
    fun a_pdf_export_picks_a_file_named_after_the_deck_and_writes_it() {
        val document = temp.newFile("talk.pptx")
        val target = File(temp.root, "out.pdf").apply { createNewFile() }
        val asked = mutableListOf<Any?>()
        // Stands in for the system's file picker: notes the name offered and answers with the target.
        val picker = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(code: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked += input
                dispatchResult(code, Activity.RESULT_OK, Intent().setData(Uri.fromFile(target)))
            }
        }
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file) },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        compose.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner {
                    override val activityResultRegistry = picker
                },
            ) {
                KernTheme { SlidesEditorScreen(Uri.fromFile(document).toString(), vm) }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("talk.pptx").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        press(label(R.string.slides_export))
        press(label(R.string.slides_export))

        assertEquals(listOf<Any?>("talk.pdf"), asked)
        assertEquals("PDF of all", target.readText())
    }
}

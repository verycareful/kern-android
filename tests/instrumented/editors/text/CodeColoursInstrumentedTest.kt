// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.R
import dev.kern.shared.DocumentFormat
import dev.kern.shared.place.PlaceStore
import dev.kern.shared.settings.KernSettings
import dev.kern.shared.settings.LocalKernSettings
import dev.kern.shared.theme.KernTheme
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A code file in the editor's own screen, coloured and checked by the real library. */
@RunWith(AndroidJUnit4::class)
class CodeColoursInstrumentedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Application
    private val dir = File(app.cacheDir, "code-colours-test")
    private val models = ViewModelStore()

    @Before
    fun makeDir() {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    @After
    fun clean() {
        instrumentation.runOnMainSync { models.clear() }
        dir.deleteRecursively()
    }

    private fun open(name: String, text: String): TextEditorViewModel {
        val file = File(dir, name).apply { writeText(text) }
        // The app opens a file where an earlier run left it.
        PlaceStore.of(app).forget(Uri.fromFile(file))
        lateinit var vm: TextEditorViewModel
        instrumentation.runOnMainSync {
            vm = TextEditorViewModel(app)
            models.put("vm", vm)
        }
        compose.setContent {
            CompositionLocalProvider(LocalKernSettings provides KernSettings.create(app)) {
                KernTheme { TextEditorScreen(Uri.fromFile(file).toString(), DocumentFormat.TEXT, vm) }
            }
        }
        compose.waitUntil(TIMEOUT_MS) { !vm.loading }
        return vm
    }

    private fun TextEditorViewModel.has(start: Int, end: Int, kind: String) =
        sourceSpans.any { it.start == start && it.end == end && it.kind == kind }

    @Test
    fun aCodeFile_isColoured_andFollowsAnEdit() {
        val vm = open("main.rs", "fn main() {}\n")
        compose.waitUntil(TIMEOUT_MS) { vm.has(0, 2, "keyword") }
        instrumentation.runOnMainSync { vm.edit(0, 0, "// \uD83D\uDE04\n", TextRange(6)) }
        compose.waitUntil(TIMEOUT_MS) { vm.has(6, 8, "keyword") }
        instrumentation.runOnMainSync { vm.edit(16, 17, "", TextRange(16)) }
        compose.waitUntil(TIMEOUT_MS) { vm.codeErrors.isNotEmpty() }
    }

    @Test
    fun aPartScrolledTo_getsItsColours() {
        val line = "let x = 1;\n"
        val vm = open("long.rs", line.repeat(LINES))
        compose.waitUntil(TIMEOUT_MS) { vm.has(0, 3, "keyword") }
        val last = line.length * (LINES - 1)
        instrumentation.runOnMainSync { vm.goToOffset(last) }
        compose.waitUntil(TIMEOUT_MS) { vm.has(last, last + 3, "keyword") }
    }

    @Test
    fun codeTooLongForTheEngine_isSaidToBeUnchecked_andShorterCodeIsNot() {
        val line = "let x = 1;\n"
        val vm = open("huge.rs", line.repeat(ENGINE_CHARS / line.length + 1))
        compose.waitUntil(TIMEOUT_MS) { vm.checkIncomplete }
        compose.onNodeWithText(app.getString(R.string.text_check_incomplete)).assertIsDisplayed()
        instrumentation.runOnMainSync { vm.edit(line.length, vm.state.text.length, "", TextRange(0)) }
        compose.waitUntil(TIMEOUT_MS) { !vm.checkIncomplete }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
        const val LINES = 2_000

        /** The longest text kernkraft reads. */
        const val ENGINE_CHARS = 1_000_000
    }
}

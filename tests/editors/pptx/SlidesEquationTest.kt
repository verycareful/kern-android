// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import dev.kern.slidesbridge.Box
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.kern.slidesbridge.SlideEdit
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The equation field, over a fake engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesEquationTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun makeDocument() {
        app.getSharedPreferences("kern_settings", 0).edit().clear().commit()
        document = temp.newFile("talk.pptx").apply { writeText("as it was") }
    }

    private fun opened(vararg texts: String): SlidesEditorViewModel {
        val vm = SlidesEditorViewModel(
            app,
            { file, _ -> FakeSlidesDeck(file, texts.toList()).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            idle()
            Thread.sleep(5)
        }
    }

    private fun written() = deck.edits.flatten().filterIsInstance<SlideEdit.PutEquation>()

    @Test
    fun an_equation_that_does_not_parse_is_kept_as_typed_and_not_applied() {
        val vm = opened("one")
        vm.equations.open()
        vm.equations.write("a)")
        assertEquals("a)", vm.equations.text)
        assertNotNull(vm.equations.refused)
        assertFalse(vm.equations.keep())
        vm.equations.write("a^2")
        assertEquals(null, vm.equations.refused)
        assertTrue(vm.equations.keep())
        assertEquals("a^2", written().last().linear)
        assertTrue(written().last().new)
    }

    @Test
    fun a_symbol_goes_where_the_caret_is() {
        val value = typedInto(TextFieldValue("ab", TextRange(1)), "()")
        assertEquals("a()b" to TextRange(3), value.text to value.selection)
    }
}

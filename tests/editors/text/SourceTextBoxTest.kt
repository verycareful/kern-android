// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.graphics.Typeface
import android.net.Uri
import android.os.Looper
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.shared.DocumentFormat
import dev.kern.shared.theme.AccentColor
import dev.kern.shared.theme.lightKernColors
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel

/** The platform text box under the source editor: what it sends the view model, what it takes back, and its styles. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceTextBoxTest {

    private lateinit var dir: File
    private val created = mutableListOf<TextEditorViewModel>()

    @Before
    fun makeDir() {
        dir = File("build/tmp/source-text-box-test").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun removeDir() {
        created.forEach { it.viewModelScope.cancel() }
        dir.deleteRecursively()
    }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(20)
        }
    }

    private fun opened(text: String): TextEditorViewModel {
        val file = File(dir, "notes.txt").apply { writeText(text) }
        val vm = TextEditorViewModel(RuntimeEnvironment.getApplication()).also { created += it }
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { !vm.loading }
        return vm
    }

    @Test
    fun typingInTheBox_reachesTheViewModel_asOneUndoStepPerWord() {
        val vm = opened("one\n")
        val box = SourceEditText(RuntimeEnvironment.getApplication(), vm)
        box.mirror(vm.state.text, vm.state.selection)
        assertEquals("one\n", box.text.toString())
        box.editableText.insert(3, " t")
        box.editableText.insert(5, "wo")
        assertEquals("one two\n", vm.state.text.toString())
        assertTrue(vm.dirty)
        vm.undo()
        assertEquals("one\n", vm.state.text.toString())
    }

    @Test
    fun theViewModelsOwnChanges_comeBackToTheBox_withTheCaret() {
        val vm = opened("abc")
        val box = SourceEditText(RuntimeEnvironment.getApplication(), vm)
        box.mirror(vm.state.text, vm.state.selection)
        box.editableText.insert(3, "d")
        vm.undo()
        box.mirror(vm.state.text, vm.state.selection)
        assertEquals("abc", box.text.toString())
        vm.edit(0, 1, "X", TextRange(1))
        box.mirror(vm.state.text, vm.state.selection)
        assertEquals("Xbc", box.text.toString())
        assertEquals(1, box.selectionStart)
        // Mirroring writes nothing back: the history holds only the two changes.
        vm.undo()
        vm.undo()
        assertEquals("abc", vm.state.text.toString())
    }

    @Test
    fun aRepaintOfTheStyles_leavesTheScrollWhereItIs_untilTheNextKeystroke() {
        val vm = opened("abc")
        val box = SourceEditText(RuntimeEnvironment.getApplication(), vm)
        box.mirror(vm.state.text, vm.state.selection)
        box.restyle(force = true)
        assertTrue(box.keepsScroll)
        assertFalse(box.bringPointIntoView(0))
        box.editableText.insert(3, "d")
        assertFalse(box.keepsScroll)
    }

    @Test
    fun stylesArePaintedOnlyOnThePartAsked_andCutToIt() {
        val colors = lightKernColors(AccentColor.SLATE)
        val styles = SourceStyles(colors)
        val spans = listOf(
            KernkraftMarkdown.SourceSpan(0, 5, "heading"),
            KernkraftMarkdown.SourceSpan(10, 30, "code_block"),
            KernkraftMarkdown.SourceSpan(40, 45, "strong"),
        )
        val ranges = SourceText.stylesIn(12, 42, "x".repeat(100), spans, emptyList(), emptyList(), -1, styles)
        assertEquals(listOf(12 to 30, 40 to 42), ranges.map { it.start to it.end })
    }

    @Test
    fun anErrorAtTheEndOfItsLineOrTheText_marksTheCharacterBeforeIt() {
        val text = "fn a() {\n  x\n"
        // A missing brace at the very end: the last character of the text is the newline.
        assertEquals(12 to 13, SourceText.errorRange(text, 13, 13))
        // At the end of a line: the last character of that line.
        assertEquals(7 to 8, SourceText.errorRange(text, 8, 8))
        // Inside a line: what it covers, or one character.
        assertEquals(3 to 4, SourceText.errorRange(text, 3, 3))
        assertEquals(0 to 2, SourceText.errorRange(text, 0, 2))
        // An empty line marks its newline, and an empty text marks nothing.
        assertEquals(0 to 1, SourceText.errorRange("\nx", 0, 0))
        assertEquals(0 to 0, SourceText.errorRange("", 0, 0))
    }

    @Test
    fun codeComments_areColouredWithoutAFontStyle() {
        val styles = SourceStyles(lightKernColors(AccentColor.SLATE))
        assertNull(styles.syntax.of("comment")?.fontStyle)
    }

    @Test
    fun theChangedPart_isFoundFromBothEnds() {
        assertEquals(Triple(2, 2, 3), SourceText.changed("abcd", "abXcd"))
        assertEquals(Triple(1, 3, 1), SourceText.changed("abcd", "ad"))
        assertEquals(Triple(0, 4, 3), SourceText.changed("abcd", "xyz"))
        assertEquals(Triple(4, 4, 5), SourceText.changed("aaaa", "aaaaa"))
        assertNull(SourceText.changed("same", "same"))
    }

    @Test
    fun aComposeStyle_becomesThePlatformsSpans() {
        val spans = SourceText.platformStyles(
            SpanStyle(color = Color.Red, background = Color.Blue, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
        )
        assertTrue(spans.any { it is ForegroundColorSpan })
        assertTrue(spans.any { it is BackgroundColorSpan })
        assertTrue(spans.any { it is StyleSpan && it.style == Typeface.BOLD })
        assertTrue(spans.any { it is UnderlineSpan })
        assertEquals(emptyList<Any>(), SourceText.platformStyles(SpanStyle()))
    }
}

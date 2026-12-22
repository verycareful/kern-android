// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.text

import android.app.Activity
import android.graphics.Typeface
import android.text.InputType
import android.text.style.CharacterStyle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import dev.kern.markdownbridge.KernkraftMarkdown
import dev.kern.shared.DocumentFormat
import dev.kern.shared.theme.AccentColor
import dev.kern.shared.theme.CodeHue
import dev.kern.shared.theme.darkKernColors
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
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
    fun aKeyboardTakingUpAWord_leavesTheFileUnchanged() {
        val vm = opened("hello")
        val box = SourceEditText(RuntimeEnvironment.getApplication(), vm)
        box.mirror(vm.state.text, vm.state.selection)
        val keyboard = box.onCreateInputConnection(EditorInfo())!!
        keyboard.setComposingRegion(0, 5)
        keyboard.setComposingText("hello", 1)
        keyboard.finishComposingText()
        assertEquals("hello", vm.state.text.toString())
        assertFalse(vm.dirty)
    }

    @Test
    fun aCutout_keepsBothSidesClear_andIsNotAddedToTheBoxsOwnMargin() {
        val box = SourceEditText(RuntimeEnvironment.getApplication(), opened("one\n"))
        val start = box.paddingLeft
        val end = box.paddingRight
        val cutout = end + 50
        box.setCutout(cutout)
        assertEquals(cutout, box.paddingRight)
        assertTrue("the numbers start past the cutout", box.paddingLeft in cutout..(start + cutout - 1))
        box.setCutout(end - 1)
        assertEquals(end, box.paddingRight)
        box.setCutout(0)
        assertEquals(start, box.paddingLeft)
    }

    // The gutter goes by the width of its digits, which only the real font metrics give.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun theTextSize_scalesTheTextTheLinesAndTheGutter_andComesBack() {
        val box = SourceEditText(RuntimeEnvironment.getApplication(), opened("one\n"))
        val (size, line, gutter) = Triple(box.textSize, box.lineHeight, box.paddingLeft)
        box.setTextScale(2f)
        assertEquals(size * 2, box.textSize, 0.5f)
        assertEquals((line * 2).toFloat(), box.lineHeight.toFloat(), 1f)
        assertTrue(box.paddingLeft > gutter)
        box.setTextScale(1f)
        assertEquals(Triple(size, line, gutter), Triple(box.textSize, box.lineHeight, box.paddingLeft))
    }

    /** A box on screen size over [LONG_LINES] lines, so that it can scroll. */
    private fun longBox(): SourceEditText {
        val vm = opened("a line\n".repeat(LONG_LINES))
        return SourceEditText(RuntimeEnvironment.getApplication(), vm).apply {
            mirror(vm.state.text, vm.state.selection)
            layoutParams = ViewGroup.LayoutParams(BOX_WIDTH, BOX_HEIGHT)
            // Twice: the line numbers ask for a wider gutter once the text is laid out.
            repeat(2) {
                measure(View.MeasureSpec.makeMeasureSpec(BOX_WIDTH, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(BOX_HEIGHT, View.MeasureSpec.EXACTLY))
                layout(0, 0, BOX_WIDTH, BOX_HEIGHT)
                showTop(0)
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
    }

    private fun SourceEditText.touch(action: Int, y: Float, down: Long) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, BOX_WIDTH / 2f, y, 0)
        onTouchEvent(event)
        event.recycle()
    }

    /** Drags up by [distance] in steps of [stepMs] and lets go. */
    private fun SourceEditText.drag(distance: Float, stepMs: Long) {
        val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, DRAG_FROM, down)
        repeat(DRAG_STEPS) {
            SystemClock.sleep(stepMs)
            touch(MotionEvent.ACTION_MOVE, DRAG_FROM - distance * (it + 1) / DRAG_STEPS, down)
        }
        touch(MotionEvent.ACTION_UP, DRAG_FROM - distance, down)
    }

    /** Draws frames for [ms], as the screen would. */
    private fun SourceEditText.frames(ms: Long) = repeat((ms / FRAME_MS).toInt()) {
        SystemClock.sleep(FRAME_MS)
        computeScroll()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aFlick_goesOnAfterTheFingerIsLifted_andComesToRest() {
        val box = longBox()
        box.drag(DRAG_PX, stepMs = 8)
        val lifted = box.scrollY
        assertTrue("the drag itself scrolls", lifted > 0)
        box.frames(200)
        assertTrue("still going: ${box.scrollY} after $lifted", box.scrollY > lifted)
        box.frames(8_000)
        val rest = box.scrollY
        box.frames(200)
        assertEquals(rest, box.scrollY)
        assertTrue(rest in lifted..box.maxScrollY)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aSlowDrag_staysWhereItWasLeft() {
        val box = longBox()
        box.drag(DRAG_PX, stepMs = 400)
        val lifted = box.scrollY
        assertTrue(lifted > 0)
        box.frames(500)
        assertEquals(lifted, box.scrollY)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aTouch_stopsTheTextWhereItIs_andLeavesTheCaret() {
        val box = longBox()
        box.drag(DRAG_PX, stepMs = 8)
        box.frames(100)
        val stopped = box.scrollY
        val down = SystemClock.uptimeMillis()
        box.touch(MotionEvent.ACTION_DOWN, DRAG_FROM, down)
        SystemClock.sleep(30)
        box.touch(MotionEvent.ACTION_UP, DRAG_FROM, down)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        box.frames(300)
        assertEquals(stopped, box.scrollY)
        assertEquals(0, box.selectionStart)
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aJump_endsTheCoasting() {
        val box = longBox()
        box.drag(DRAG_PX, stepMs = 8)
        box.frames(100)
        box.showTop(0)
        box.frames(300)
        assertEquals(0, box.scrollY)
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
    fun eachTextLine_isNumberedOnce_andItsWrappedPartsAreNot() {
        // "one two" wrapped after "one ", then "three", then an empty last line.
        val text = "one two\nthree\n"
        assertEquals(listOf(1, 0, 2, 3), SourceText.lineNumbers(text, intArrayOf(0, 4, 8, 14)).toList())
    }

    @Test
    fun syntax_errors_andMatches_areAppliedInThatOrder_soTheLaterOnesShow() {
        assertTrue(SourceText.priorityOf(0) > SourceText.priorityOf(1))
        assertTrue(SourceText.priorityOf(1) > SourceText.priorityOf(2))
        assertTrue(SourceText.priorityOf(2) > 0)
    }

    @Test
    fun everyCodeKind_hasItsOwnColour_inLightAndDark() {
        val kinds = listOf("keyword", "tag", "string", "number", "type", "function", "property", "operator", "comment")
        for (colors in listOf(lightKernColors(AccentColor.SLATE), darkKernColors(AccentColor.SLATE))) {
            val syntax = SourceStyles(colors).syntax
            val seen = kinds.map { kind -> requireNotNull(syntax.of(kind)?.color) { kind } }
            assertEquals(kinds.size, seen.toSet().size)
            assertTrue(colors.text !in seen)
        }
        assertEquals(CodeHue.entries.size, CodeHue.entries.map { it.light }.toSet().size)
        assertEquals(CodeHue.entries.size, CodeHue.entries.map { it.dark }.toSet().size)
    }

    @Test
    fun aCodeFile_takesNoSpellingSuggestions_andOtherTextKeepsThem() {
        val vm = opened("abc")
        val box = SourceEditText(RuntimeEnvironment.getApplication(), vm)
        box.setCode(true)
        assertTrue(box.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        box.setCode(false)
        assertEquals(0, box.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        assertTrue(box.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
    }

    @Test
    fun aRepaint_keepsTheStylesThatDidNotChange_andMovesTheRest() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val file = File(dir, "main.rs").apply { writeText("one two three\n") }
        val vm = TextEditorViewModel(RuntimeEnvironment.getApplication()).also { created += it }
        var keyword = 0
        vm.language = { _, _ -> KernkraftMarkdown.CodeLanguage("rust", "Rust", null) }
        val engine = FakeCodeEngine(colours = { _, _, _ -> listOf(KernkraftMarkdown.CodeSpan(keyword, keyword + 3, "keyword")) })
        vm.codeEngine = engine
        vm.onPaintedPart(0, 3)
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { vm.sourceSpans.isNotEmpty() }
        val box = SourceEditText(activity, vm)
        activity.setContentView(box)
        box.setColours(lightKernColors(AccentColor.SLATE), SourceStyles(lightKernColors(AccentColor.SLATE)))
        box.mirror(vm.state.text, vm.state.selection)
        box.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        box.layout(0, 0, 1080, 800)
        box.restyle(force = true)
        Snapshot.sendApplyNotifications()
        waitFor { engine.asked.last() == 0 to box.editableText.length }
        val spans = { box.editableText.getSpans(0, box.editableText.length, CharacterStyle::class.java).toSet() }
        val first = spans()
        assertEquals(1, first.size)
        box.restyle(force = true)
        assertEquals(first, spans())
        keyword = 4
        vm.edit(13, 13, "!", TextRange(14))
        Snapshot.sendApplyNotifications()
        waitFor { vm.sourceSpans.firstOrNull()?.start == 4 }
        box.mirror(vm.state.text, vm.state.selection)
        box.restyle(force = true)
        val moved = spans()
        assertTrue(moved.none { it in first })
        assertEquals(listOf(4 to 7), moved.map { box.editableText.getSpanStart(it) to box.editableText.getSpanEnd(it) })
    }

    @Test
    fun aBoxLaidOutBeforeItsText_asksForTheColoursOfTheText() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val file = File(dir, "main.rs").apply { writeText("one two three\n") }
        val vm = TextEditorViewModel(RuntimeEnvironment.getApplication()).also { created += it }
        val engine = FakeCodeEngine()
        vm.language = { _, _ -> KernkraftMarkdown.CodeLanguage("rust", "Rust", null) }
        vm.codeEngine = engine
        vm.start(Uri.fromFile(file.absoluteFile).toString(), DocumentFormat.TEXT)
        waitFor { !vm.loading }
        val box = SourceEditText(activity, vm)
        activity.setContentView(box)
        box.setColours(lightKernColors(AccentColor.SLATE), SourceStyles(lightKernColors(AccentColor.SLATE)))
        box.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        box.layout(0, 0, 1080, 800)
        box.mirror(vm.state.text, vm.state.selection)
        waitFor { Snapshot.sendApplyNotifications(); engine.asked.lastOrNull() == 0 to 14 }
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

    private companion object {
        const val LONG_LINES = 2_000
        const val BOX_WIDTH = 1_000
        const val BOX_HEIGHT = 1_600
        const val DRAG_FROM = 1_400f
        const val DRAG_PX = 800f
        const val DRAG_STEPS = 10
        const val FRAME_MS = 16L
    }
}

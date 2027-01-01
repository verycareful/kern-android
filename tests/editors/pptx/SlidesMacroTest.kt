// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.net.Uri
import android.os.Looper
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import dev.kern.R
import dev.kern.i18n.asString
import dev.kern.shared.theme.KernTheme
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.DeckMacros
import dev.kern.slidesbridge.FailureKind
import dev.kern.slidesbridge.Macro
import dev.kern.slidesbridge.MacroAnswer
import dev.kern.slidesbridge.MacroEvent
import dev.kern.slidesbridge.MacroFailure
import dev.kern.slidesbridge.MacroModule
import dev.kern.slidesbridge.MacroNotice
import dev.kern.slidesbridge.MacroScreen
import dev.kern.slidesbridge.MacroShape
import dev.kern.slidesbridge.NoticeKind
import dev.kern.slidesbridge.ShowMove
import dev.kern.slidesbridge.ShowOp
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.GraphicsMode

private const val CODE = "Sub Ask()\r\nShell \"calc\"\r\nEnd Sub\r\nSub Jump(clicked As Shape)\r\nEnd Sub\r\n"

private val MACROS = DeckMacros(
    modules = listOf(MacroModule("Module1", CODE)),
    macros = listOf(Macro("Module1.Ask", false), Macro("Module1.Jump", true)),
    notices = listOf(
        MacroNotice(NoticeKind.AUTOMATIC, "Module1", 1, "Auto_Open"),
        MacroNotice(NoticeKind.REFUSED, "Module1", 2, "Shell"),
    ),
    problem = null,
)

/** A deck's macros: asked about, run off the main thread, with their boxes and Stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesMacroTest {

    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var document: File
    private lateinit var deck: FakeSlidesDeck
    private val store = ViewModelStore()

    /** What the macro's thread was answered, in order. */
    private val answers = CopyOnWriteArrayList<MacroAnswer?>()

    @Before
    fun makeDocument() {
        document = temp.newFile("talk.pptm").apply { writeText("as it was") }
    }

    @After
    fun close() = store.clear()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Runs the main thread until [done], while the macro's own thread works. */
    private fun until(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done()) {
            check(System.currentTimeMillis() < end) { "it did not happen" }
            idle()
            Thread.sleep(2)
        }
        idle()
    }

    private fun opened(macros: DeckMacros = MACROS): SlidesEditorViewModel {
        val opener = DeckOpener { file, _ -> FakeSlidesDeck(file, listOf("One", "Two")).also { deck = it; it.deckMacros = macros } }
        val provider = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SlidesEditorViewModel(app, opener, Dispatchers.Unconfined, Dispatchers.Unconfined) as T
            },
        )
        val vm = provider["vm${System.nanoTime()}", SlidesEditorViewModel::class.java]
        vm.start(Uri.fromFile(document).toString())
        idle()
        vm.look(Looking(1f, 1f, Box(0f, 0f, 960f, 540f)))
        idle()
        return vm
    }

    private fun SlidesEditorViewModel.finish() = until { macros.running == null }

    private fun show(vm: SlidesEditorViewModel) {
        compose.setContent { KernTheme { MacroOverlay(vm.macros) } }
    }

    private fun text(id: Int, vararg args: Any) = app.getString(id, *args)

    /** A run that shows one box and records the answer. */
    private fun asking(event: MacroEvent): (MacroScreen) -> dev.kern.slidesbridge.MacroRun = { screen ->
        answers += screen.take(event)
        deck.macroDone()
    }

    @Test
    fun opening_or_starting_a_show_runs_nothing() {
        val vm = opened()
        vm.startShow(null)
        idle()
        assertTrue(vm.show.running)
        assertNull(vm.macros.pending)
        assertTrue(deck.macroRuns.isEmpty())
        assertEquals(MACROS, vm.macros.found)
    }

    @Test
    fun a_macro_asks_before_it_runs_and_cancel_runs_nothing() {
        val vm = opened()
        vm.macros.ask("Module1.Ask")
        idle()
        assertEquals("Module1.Ask", vm.macros.pending?.name)
        assertTrue(deck.macroRuns.isEmpty())
        vm.macros.cancel()
        idle()
        assertNull(vm.macros.pending)
        assertTrue(deck.macroRuns.isEmpty())
        // Saying no is not remembered: the next pick asks again.
        vm.macros.ask("Module1.Ask")
        assertNotNull(vm.macros.pending)
    }

    @Test
    fun the_answer_holds_until_the_deck_is_closed_and_is_not_kept_after() {
        val vm = opened()
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        vm.finish()
        vm.macros.ask("ask")
        assertNull("asked once for the deck", vm.macros.pending)
        vm.finish()
        assertEquals(listOf("Module1.Ask", "Module1.Ask"), deck.macroRuns.map { it.first })
        val again = opened()
        again.macros.ask("Module1.Ask")
        assertNotNull("a deck opened again asks again", again.macros.pending)
    }

    @Test
    fun the_prompt_shows_the_code_and_what_to_look_at_with_cancel_focused() {
        val vm = opened()
        show(vm)
        vm.macros.ask("Module1.Ask")
        compose.waitForIdle()
        compose.onNodeWithText("Shell \"calc\"").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.slides_macro_notice_refused, "Shell", "Module1", 2)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.slides_macro_notice_automatic, "Auto_Open", "Module1", 1)).assertIsDisplayed()
        compose.onNodeWithTag(MACRO_CANCEL_TAG).assertIsFocused()
        compose.onNodeWithTag(MACRO_CANCEL_TAG).performClick()
        assertNull(vm.macros.pending)
        assertTrue(deck.macroRuns.isEmpty())
    }

    @Test
    fun a_project_that_cannot_be_read_says_so_and_offers_no_run() {
        val broken = MacroFailure(FailureKind.SYNTAX, "Module1", 3, null, "Module1, line 3: not VBA")
        val vm = opened(MACROS.copy(macros = emptyList(), problem = broken))
        show(vm)
        vm.macros.ask("Module1.Ask")
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.slides_macros_problem, broken.message)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.slides_macros_run)).assertDoesNotExist()
    }

    @Test
    fun the_window_answers_while_a_macro_loops() {
        val vm = opened()
        deck.macroBody = { screen ->
            while (!deck.macroStopped) {
                screen.take(MacroEvent.Print("round"))
                Thread.sleep(1)
            }
            deck.macroDone(MacroFailure(FailureKind.STOPPED, null, null, null, "the macro was stopped"))
        }
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { deck.macroRuns.isNotEmpty() }
        assertEquals("Module1.Ask", vm.macros.running)
        val result = arrayOfNulls<Boolean>(1)
        vm.save { ok, reason ->
            result[0] = ok
            assertEquals(text(R.string.slides_macro_busy), reason?.asString(app))
        }
        assertEquals("nothing is saved while a macro runs", false, result[0])
        vm.macros.stop()
        vm.finish()
        assertNull("stopping is not a failure", vm.macros.failure)
    }

    @Test
    fun a_message_box_text_is_shown_as_text() {
        val vm = opened()
        show(vm)
        deck.macroBody = asking(MacroEvent.Message("<b>Hi</b> http://example.com\rsecond", 0, "Quiz"))
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { vm.macros.box != null }
        compose.onNodeWithText("<b>Hi</b> http://example.com\nsecond").assertIsDisplayed()
        compose.onNodeWithText("Quiz").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.common_ok)).performClick()
        vm.finish()
        assertEquals(listOf<MacroAnswer?>(MacroAnswer.Button(1)), answers.toList())
    }

    @Test
    fun a_yes_or_no_box_answers_with_its_vb_value_and_focuses_its_default() {
        val vm = opened()
        show(vm)
        // vbYesNo with vbDefaultButton2.
        deck.macroBody = asking(MacroEvent.Message("Sure?", 4 or 256, ""))
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { vm.macros.box != null }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.slides_macro_no)).assertIsFocused()
        compose.onNodeWithText(text(R.string.slides_macro_yes)).performClick()
        vm.finish()
        assertEquals(listOf<MacroAnswer?>(MacroAnswer.Button(6)), answers.toList())
    }

    @Test
    fun an_input_box_answers_what_is_typed() {
        val vm = opened()
        show(vm)
        deck.macroBody = asking(MacroEvent.Input("Name?", "Quiz", "nobody"))
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { vm.macros.box != null }
        compose.onNodeWithTag(MACRO_INPUT_TAG).performTextReplacement("Ada")
        vm.macros.box!!.answer(MacroAnswer.Text("Ada"))
        vm.finish()
        assertEquals(listOf<MacroAnswer?>(MacroAnswer.Text("Ada")), answers.toList())
    }

    @Test
    fun stop_leaves_a_waiting_box_unanswered() {
        val vm = opened()
        deck.macroBody = asking(MacroEvent.Message("Wait", 0, ""))
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { vm.macros.box != null }
        vm.macros.stop()
        vm.finish()
        assertTrue(deck.macroStopped)
        assertEquals(listOf<MacroAnswer?>(null), answers.toList())
        assertNull(vm.macros.box)
    }

    @Test
    fun a_failed_macro_asks_whether_to_keep_what_it_did_and_says_why() {
        val vm = opened()
        show(vm)
        val failed = MacroFailure(FailureKind.RUNTIME, "Module1", 2, null, "Module1, line 2: run-time error 9")
        deck.macroBody = { screen ->
            answers += screen.take(MacroEvent.Keep(failed))
            deck.macroDone(failed, modified = true)
        }
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { vm.macros.box != null }
        compose.onNodeWithText(text(R.string.common_undo)).performClick()
        vm.finish()
        assertEquals(listOf<MacroAnswer?>(MacroAnswer.Keep(false)), answers.toList())
        compose.waitForIdle()
        compose.onNodeWithText(failed.message).assertIsDisplayed()
        assertTrue(vm.dirty)
    }

    @Test
    fun what_a_macro_changes_is_drawn_and_marks_the_deck() {
        val vm = opened()
        val slide = vm.slides.first().id
        deck.macroBody = { screen ->
            screen.take(MacroEvent.Changed(dev.kern.slidesbridge.Changes(listOf(slide), emptyList(), null, null, null, true, true, false)))
            deck.macroDone(modified = true)
        }
        assertFalse(vm.dirty)
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        vm.finish()
        assertTrue(vm.dirty)
        assertTrue(vm.canUndo)
        assertEquals("the shown slide is given to the macro", slide, deck.macroRuns.single().third)
    }

    @Test
    fun a_show_button_asks_then_runs_its_macro_with_the_shape_pressed() {
        val vm = opened()
        val slide = vm.slides.first().id
        deck.showing.answers += standing(ShowMove.Slide(null, slide, true), slide)
        vm.startShow(null)
        idle()
        deck.showing.answers += standing(ShowMove.Refused("macro", "Jump"), slide)
        vm.show.press(150f, 150f)
        idle()
        val pending = vm.macros.pending!!
        assertEquals("Module1.Jump", pending.name)
        assertEquals(MacroShape(slide, TEXT_SHAPE), pending.shape)
        assertFalse(vm.show.refused)
        // The show does not move on while the question stands.
        val asked = deck.showing.asked.size
        vm.show.next()
        idle()
        assertEquals(asked, deck.showing.asked.size)
        vm.macros.confirm()
        vm.finish()
        assertEquals(MacroShape(slide, TEXT_SHAPE), deck.macroRuns.single().second)
        vm.show.next()
        idle()
        assertEquals(ShowOp.Next, deck.showing.asked.last())
    }

    @Test
    fun a_macro_that_moves_the_show_moves_it() {
        val vm = opened()
        val (first, second) = vm.slides.map { it.id }
        deck.showing.answers += standing(ShowMove.Slide(null, first, true), first)
        vm.startShow(null)
        idle()
        deck.macroBody = { screen ->
            screen.take(MacroEvent.Show(standing(ShowMove.Slide(first, second, true), second)))
            deck.macroDone()
        }
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        vm.finish()
        assertEquals(second, vm.show.standing?.slide)
        assertEquals(second, vm.show.scene?.slide)
    }

    @Test
    fun nothing_under_a_running_macro_is_touched() {
        val vm = opened()
        var touches = 0
        compose.setContent {
            KernTheme {
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxSize().testTag("under").pointerInput(Unit) { detectTapGestures { touches++ } },
                )
                MacroOverlay(vm.macros)
            }
        }
        deck.macroBody = {
            while (!deck.macroStopped) Thread.sleep(1)
            deck.macroDone()
        }
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        compose.waitForIdle()
        compose.onNodeWithTag(MACRO_RUNNING_TAG).performTouchInput { click(topCenter) }
        compose.waitForIdle()
        assertEquals(0, touches)
        compose.onNodeWithText(text(R.string.slides_macro_stop)).performClick()
        vm.finish()
        assertTrue(deck.macroStopped)
    }

    @Test
    fun a_button_naming_no_macro_says_so() {
        val vm = opened()
        vm.macros.ask("Gone")
        assertNull(vm.macros.pending)
        assertEquals(text(R.string.slides_macro_missing, "Gone"), vm.macros.failure?.asString(app))
    }

    @Test
    fun leaving_the_screen_stops_the_macro_and_then_closes_the_deck() {
        val vm = opened()
        deck.macroBody = asking(MacroEvent.Message("Wait", 0, ""))
        vm.macros.ask("Module1.Ask")
        vm.macros.confirm()
        until { vm.macros.box != null }
        store.clear()
        until { deck.closed }
        assertTrue(deck.macroStopped)
        assertEquals(listOf<MacroAnswer?>(null), answers.toList())
    }

    @Test
    fun a_controls_private_handler_is_asked_for_though_the_list_leaves_it_out() {
        val vm = opened()
        vm.macros.ask("Module1.CommandButton1_Click")
        assertEquals("Module1.CommandButton1_Click", vm.macros.pending?.name)
        vm.macros.cancel()
        vm.macros.ask("Slide9.CommandButton1_Click")
        assertNull(vm.macros.pending)
    }
}

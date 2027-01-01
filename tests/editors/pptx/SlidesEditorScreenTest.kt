// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.compose.ui.test.performTextInput
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.Box
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.kern.R
import dev.kern.shared.theme.KernTheme
import dev.kern.slidesbridge.Cells
import dev.kern.slidesbridge.ClipStart
import dev.kern.slidesbridge.MediaChange
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.ParagraphChange
import dev.kern.slidesbridge.RunChange
import dev.kern.slidesbridge.ShowClip
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.Spacing
import dev.kern.slidesbridge.TabAlign
import dev.kern.slidesbridge.TabStop
import dev.kern.slidesbridge.TableDetails
import dev.kern.slidesbridge.TableOp
import dev.kern.slidesbridge.TextBoxChange
import dev.kern.slidesbridge.TextCaps
import dev.kern.slidesbridge.TextHighlight
import java.io.File
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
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
import org.robolectric.annotation.Config

/** The presentation screen: slides in the bottom row, tools above them, and tapping text to type. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
class SlidesEditorScreenTest {

    private val temp = TemporaryFolder()

    @get:Rule(order = 0)
    val files = temp

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var vm: SlidesEditorViewModel
    private lateinit var deck: FakeSlidesDeck

    @Before
    fun show() {
        val document = temp.newFile("talk.pptx")
        vm = SlidesEditorViewModel(
            app,
            { file: File, _: String? -> FakeSlidesDeck(file, listOf("Hello world", "Second")).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        compose.setContent { KernTheme { SlidesEditorScreen(Uri.fromFile(document).toString(), vm) } }
        compose.waitForIdle()
    }

    private fun label(id: Int) = app.getString(id)

    @Test
    fun a_screen_reader_hears_the_slides_number_and_selects_an_object_by_its_text() {
        compose.onNodeWithTag(SLIDE_CANVAS_TAG)
            .assertContentDescriptionEquals(app.getString(R.string.slides_a11y_slide, 1, 2))
        compose.onNodeWithContentDescription("Hello world").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf(TEXT_SHAPE), vm.objects.selected)
    }

    @Test
    fun a_screen_reader_hears_the_show_and_moves_through_it() {
        compose.runOnIdle { vm.show.start(vm.slides.first().id) }
        compose.waitForIdle()
        val slide = app.getString(R.string.slides_a11y_slide, 1, 2)
        val shown = compose.onNodeWithContentDescription("$slide. Hello world")
        val node = shown.fetchSemanticsNode()
        assertEquals(
            listOf(label(R.string.slides_a11y_previous_slide), label(R.string.slides_show_end)),
            node.config[SemanticsActions.CustomActions].map { it.label },
        )
        val before = deck.showing.asked.size
        shown.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(deck.showing.asked.size > before)
    }

    @Test
    fun a_finger_on_the_slide_draws_while_drawing_is_on() {
        compose.runOnIdle { vm.startDrawing() }
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { swipe(slidePoint(100f, 300f), slidePoint(500f, 300f)) }
        compose.waitForIdle()
        val stroke = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().single().op as ObjectOp.AddStroke
        assertTrue(stroke.points.size > 1)
        assertTrue(stroke.points.last().x > stroke.points.first().x)
    }

    @Test
    fun a_finger_on_a_models_middle_turns_it_and_elsewhere_on_it_moves_it() {
        val file = temp.newFile("cube.glb")
        compose.runOnIdle { vm.insertModel(Uri.fromFile(file)) }
        compose.waitForIdle()
        fun ops() = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().map { it.op }
        val before = ops().size
        // The box of a new model is the middle 0.6 of the slide: 192..768 across, 108..432 down.
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { swipe(slidePoint(480f, 270f), slidePoint(640f, 270f)) }
        compose.waitForIdle()
        val turn = ops().drop(before).single() as ObjectOp.RotateModel
        assertTrue(turn.aboutUp > 0)
        assertEquals(0.0, turn.aboutRight, 0.5)
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { swipe(slidePoint(300f, 200f), slidePoint(300f, 320f)) }
        compose.waitForIdle()
        assertTrue(ops().last() is ObjectOp.Move)
    }

    @Test
    fun a_selected_model_offers_its_views() {
        val file = temp.newFile("cube.glb")
        compose.runOnIdle { vm.insertModel(Uri.fromFile(file)) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(label(R.string.slides_model)).performClick()
        compose.onNodeWithText(label(R.string.slides_model_back)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        val view = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().last().op as ObjectOp.SetView
        assertEquals(listOf(0.0, 180.0, 0.0), view.turns)
    }

    @Test
    fun back_leaves_master_view_without_loss() {
        compose.runOnIdle { vm.openPage(LAYOUT_PAGE) }
        compose.runOnIdle { vm.objects.insertShape("rect") }
        compose.runOnIdle { vm.objects.clear() }
        compose.onNodeWithText(label(R.string.slides_master_view)).assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertNull(vm.masterPage)
        assertTrue(vm.dirty)
        assertEquals(1, deck.edits.size)
    }

    @Test
    fun the_font_sheet_changes_the_font_its_place_on_the_line_and_its_highlight() {
        // Inside a word, so the whole word takes each change.
        tapText(2)
        fun open() = compose.onNodeWithContentDescription(label(R.string.slides_font)).performSemanticsAction(SemanticsActions.OnClick)
        fun tap(text: Int) {
            compose.onNodeWithText(label(text)).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        open()
        tap(R.string.slides_superscript)
        open()
        tap(R.string.slides_subscript)
        open()
        tap(R.string.slides_small_caps)
        open()
        tap(R.string.slides_no_highlight)
        open()
        tap(R.string.slides_theme_heading)
        open()
        tap(R.string.slides_underline_wavy)
        open()
        tap(R.string.slides_strike_double)
        open()
        compose.onNode(hasSetTextAction()).performTextReplacement("Arial")
        tap(R.string.common_ok)
        assertEquals(
            listOf(
                RunChange(baseline = 30.0),
                RunChange(baseline = -25.0),
                RunChange(caps = TextCaps.SMALL),
                RunChange(highlight = TextHighlight.None),
                RunChange(typeface = "+mj-lt"),
                RunChange(underlineStyle = "wavy"),
                RunChange(doubleStrike = true),
                RunChange(typeface = "Arial"),
            ),
            deck.styles.map { it.third },
        )
    }

    @Test
    fun the_paragraph_sheet_sets_the_spacing_and_the_direction_of_text() {
        tapText(5)
        fun open() = compose.onNodeWithContentDescription(label(R.string.ppt_para_align)).performSemanticsAction(SemanticsActions.OnClick)
        fun tap(text: String) {
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        open()
        tap(label(R.string.slides_right_to_left))
        open()
        tap("1.5")
        assertEquals(
            listOf(ParagraphChange(rtl = true), ParagraphChange(line = Spacing.Percent(150.0))),
            deck.edits.flatten().filterIsInstance<SlideEdit.Paragraph>().map { it.change },
        )
    }

    @Test
    fun a_table_takes_a_column_width_a_row_height_and_pasted_cells() {
        deck.table = TableDetails(2, 2, emptyList())
        compose.runOnIdle { vm.objects.insertShape("rect") }
        compose.waitForIdle()
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("cells", "a\tb\n1\t2"))
        fun open() = compose.onNodeWithContentDescription(label(R.string.slides_table)).performSemanticsAction(SemanticsActions.OnClick)
        fun tap(text: Int) {
            compose.onNodeWithText(label(text)).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        open()
        compose.onNode(hasSetTextAction() and hasContentDescription(label(R.string.slides_column_width))).performTextReplacement("72")
        tap(R.string.common_ok)
        open()
        compose.onNode(hasSetTextAction() and hasContentDescription(label(R.string.slides_row_height))).performTextReplacement("30,5")
        tap(R.string.common_ok)
        open()
        compose.onNode(hasSetTextAction() and hasContentDescription(label(R.string.slides_cell_margins))).performTextReplacement("4")
        tap(R.string.common_ok)
        open()
        tap(R.string.slides_paste_cells)
        val tables = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().mapNotNull { it.op as? ObjectOp.Table }.map { it.op }
        assertEquals(
            listOf(
                TableOp.ResizeColumn(0, 72.0),
                TableOp.ResizeColumn(1, 72.0),
                TableOp.ResizeRow(0, 30.5),
                TableOp.ResizeRow(1, 30.5),
                TableOp.CellText(Cells(0, 0, 2, 2), margin = 4.0),
                TableOp.Paste(0, 0, "a\tb\n1\t2"),
            ),
            tables,
        )
    }

    @Test
    fun a_picked_video_is_put_on_the_slide_and_its_playing_is_set() {
        val file = temp.newFile("walk.mp4").apply { writeText("frames") }
        compose.runOnIdle { vm.insertMedia(Uri.fromFile(file)) }
        compose.waitForIdle()
        assertEquals(listOf("mp4" to "frames"), deck.mediaInserted)
        val shape = vm.objects.selected.single()
        deck.showing.slideClips = listOf(ShowClip(shape, "walk", video = true, embedded = true, contentType = "video/mp4", size = 6))
        compose.runOnIdle { vm.objects.clear() }
        compose.runOnIdle { vm.objects.select(listOf(shape)) }
        compose.waitForIdle()
        fun open() = compose.onNodeWithContentDescription(label(R.string.slides_playback)).performSemanticsAction(SemanticsActions.OnClick)
        fun tap(text: Int) {
            compose.onNodeWithText(label(text)).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        open()
        tap(R.string.slides_loop)
        open()
        tap(R.string.slides_starts_auto)
        open()
        compose.onNode(hasSetTextAction() and hasContentDescription(label(R.string.slides_trim_start))).performTextReplacement("1.5")
        tap(R.string.common_ok)
        val changes = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().mapNotNull { it.op as? ObjectOp.SetMedia }
        assertEquals(
            listOf(
                MediaChange(loop = true),
                MediaChange(start = ClipStart.AUTOMATICALLY),
                MediaChange(trim = 1500.0 to 0.0),
            ),
            changes.map { it.change },
        )
    }

    @Test
    fun a_shape_is_changed_into_another_from_its_arrange_sheet() {
        compose.runOnIdle { vm.objects.insertShape("rect") }
        compose.waitForIdle()
        fun tap(text: Int) {
            compose.onNodeWithText(label(text)).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription(label(R.string.slides_arrange)).performSemanticsAction(SemanticsActions.OnClick)
        tap(R.string.slides_change_shape)
        tap(R.string.slides_shape_heart)
        val op = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().last().op
        assertEquals(ObjectOp.SetShape(vm.objects.selected.single(), "heart"), op)
    }

    @Test
    fun a_tab_stop_is_added_from_the_paragraph_sheet() {
        tapText(2)
        compose.onNodeWithContentDescription(label(R.string.ppt_para_align)).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasSetTextAction() and hasContentDescription(label(R.string.slides_tab_position))).performTextReplacement("72")
        compose.onNodeWithText(label(R.string.slides_tab_add)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(
            listOf(ParagraphChange(tabs = listOf(TabStop(72.0, TabAlign.LEFT)))),
            deck.edits.flatten().filterIsInstance<SlideEdit.Paragraph>().map { it.change },
        )
    }

    @Test
    fun text_is_given_a_word_art_shape_from_the_text_box_sheet() {
        compose.runOnIdle { vm.objects.insertShape("rect") }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(label(R.string.slides_text_box)).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(label(R.string.slides_warp_arch_up)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        val op = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().last().op as ObjectOp.SetTextBox
        assertEquals(TextBoxChange(warp = "textArchUp"), op.change)
    }

    /** Where the slide point is in the canvas. */
    private fun slidePoint(x: Float, y: Float): Offset {
        val canvas = compose.onNodeWithTag(SLIDE_CANVAS_TAG).fetchSemanticsNode()
        val padding = with(compose.density) { 16.dp.toPx() }
        val width = canvas.size.width.toFloat()
        val height = canvas.size.height.toFloat()
        val fit = min((width - 2 * padding) / 960f, (height - 2 * padding) / 540f)
        return Offset(width / 2 - 480f * fit + x * fit, height / 2 - 270f * fit + y * fit)
    }

    private fun tapText(offset: Int) {
        val at = slidePoint(TEXT_BOX.x + offset * CHAR_WIDTH, TEXT_BOX.y + LINE_HEIGHT / 2)
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { click(at) }
        compose.waitForIdle()
    }

    private fun androidx.compose.ui.test.TouchInjectionScope.click(at: Offset) {
        down(at)
        up()
    }

    @Test
    fun the_counter_and_tools_stand_at_the_bottom_and_text_tools_wait_for_text() {
        compose.onNodeWithText("1 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.ppt_all_slides)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.fmt_bold)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(label(R.string.common_undo)).assertIsNotEnabled()
    }

    @Test
    fun a_tap_in_text_puts_the_caret_there_and_the_keyboard_types_into_it() {
        tapText(5)
        assertNotNull(vm.editor)
        assertEquals(5, vm.editor!!.state.focus)
        compose.onNodeWithContentDescription(label(R.string.fmt_bold)).assertIsEnabled()
        val view = SlideInputView(app).apply { input = vm }
        val connection = view.onCreateInputConnection(EditorInfo())!!
        compose.runOnIdle { connection.commitText(",", 1) }
        compose.waitForIdle()
        assertEquals("Hello, world", deck.text())
        compose.onNodeWithContentDescription(label(R.string.common_undo)).assertIsEnabled()
    }

    @Test
    fun a_tap_off_the_slide_text_keeps_the_bars_and_ends_typing() {
        tapText(5)
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { click(slidePoint(20f, 20f)) }
        compose.waitForIdle()
        assertNull(vm.editor)
        compose.onNodeWithText("1 / 2").assertIsDisplayed()
    }

    @Test
    fun a_long_press_selects_a_word() {
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput {
            longClick(slidePoint(TEXT_BOX.x + 8 * CHAR_WIDTH, TEXT_BOX.y + 5f))
        }
        compose.waitForIdle()
        assertEquals("world", vm.editor?.state?.selected)
    }

    @Test
    fun all_slides_goes_to_the_one_picked() {
        compose.onNodeWithContentDescription(label(R.string.ppt_all_slides)).performClick()
        compose.waitForIdle()
        // Under Robolectric a touch does not reach a bottom sheet's window, so the row is pressed by its action.
        compose.onNodeWithContentDescription(app.getString(R.string.slides_slide_number, 2))
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, vm.currentSlide)
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
    }

    @Test
    fun a_text_box_control_is_typed_into_where_it_stands() {
        compose.runOnIdle {
            deck.controls = listOf(control(21, ControlKind.TEXT_BOX, "TextBox1", Box(200f, 200f, 300f, 60f), "Sam"))
            vm.goToSlide(1)
            vm.goToSlide(0)
        }
        compose.waitForIdle()
        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { click(slidePoint(220f, 220f)) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("TextBox1").performTextInput(" and Ann")
        compose.onNodeWithContentDescription(label(R.string.common_ok)).performClick()
        compose.waitForIdle()
        assertNull(vm.controlTyping)
        val put = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().single().op
        assertEquals(ObjectOp.SetControl(21, "Sam and Ann"), put)
    }
}

/** A slide has fixed coordinates: in a right to left app its objects stay where the file puts them and follow the finger. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-ldrtl-w400dp-h900dp")
class SlidesRightToLeftScreenTest {

    private val temp = TemporaryFolder()

    @get:Rule(order = 0)
    val files = temp

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun a_picture_is_picked_where_it_stands_and_moves_with_the_finger() {
        lateinit var deck: FakeSlidesDeck
        val vm = SlidesEditorViewModel(
            RuntimeEnvironment.getApplication(),
            { file: File, _: String? -> FakeSlidesDeck(file, listOf("Hello"), pictured = true).also { deck = it } },
            Dispatchers.Unconfined,
            Dispatchers.Unconfined,
        )
        val document = temp.newFile("talk.pptx")
        compose.setContent { KernTheme { SlidesEditorScreen(Uri.fromFile(document).toString(), vm) } }
        compose.waitForIdle()

        val canvas = compose.onNodeWithTag(SLIDE_CANVAS_TAG).fetchSemanticsNode()
        val padding = with(compose.density) { 16.dp.toPx() }
        val width = canvas.size.width.toFloat()
        val height = canvas.size.height.toFloat()
        val fit = min((width - 2 * padding) / 960f, (height - 2 * padding) / 540f)
        val middle = Offset(width / 2 + (PICTURE_BOX.x + 100f - 480f) * fit, height / 2 + (PICTURE_BOX.y + 50f - 270f) * fit)

        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput { click(middle) }
        compose.waitForIdle()
        assertEquals(listOf(PICTURE_SHAPE), vm.objects.selected)

        compose.onNodeWithTag(SLIDE_CANVAS_TAG).performTouchInput {
            swipe(middle, middle + Offset(100f * fit, 0f), durationMillis = 400)
        }
        compose.waitForIdle()
        val move = deck.edits.flatten().filterIsInstance<SlideEdit.Objects>().map { it.op }.filterIsInstance<ObjectOp.Move>().single()
        assertTrue(move.dx > 50f)
        assertEquals(0f, move.dy, 1f)
    }
}

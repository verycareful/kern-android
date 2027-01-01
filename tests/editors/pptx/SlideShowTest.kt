// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import org.junit.Assert.assertNotNull
import dev.kern.slidesbridge.ControlKind
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.ModelAnimation
import dev.kern.slidesbridge.ShowFrame
import dev.kern.slidesbridge.ShowMove
import dev.kern.slidesbridge.ShowOp
import dev.kern.slidesbridge.ShowPiece
import dev.kern.slidesbridge.SlideTransition
import dev.kern.slidesbridge.TransitionPiece
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.kern.shared.theme.KernTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlideShowTest {

    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val compose = createComposeRule()

    private var time = 0L

    private fun open(): Pair<SlideShow, FakeSlidesDeck> {
        val deck = FakeSlidesDeck(File(temp.root, "a.pptx"), listOf("One", "Two"))
        val show = SlideShow(CoroutineScope(Dispatchers.Unconfined), { deck }, Dispatchers.Unconfined, { time }) { throw it }
        show.resize(1f)
        return show to deck
    }

    private fun FakeSlidesDeck.answer(move: ShowMove, slide: Int? = opened.slides.first().id, duration: Double? = 0.0) {
        showing.answers += standing(move, slide, duration = duration)
    }

    private fun arriving(slide: Int, forward: Boolean = true) = ShowMove.Slide(null, slide, forward)

    @Test
    fun a_model_with_an_animation_plays_it_over_and_over_from_the_slides_arrival() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        val shape = deck.insertModel(slide, temp.newFile("walk.glb").path, Box(100f, 100f, 200f, 200f)).shapes.single()
        deck.modelAnimations = listOf(ModelAnimation("walk", 400.0), ModelAnimation("wave", 900.0))
        deck.answer(arriving(slide))
        time = 1000
        show.start(slide)
        assertTrue(show.animating)
        time = 1300
        show.tick()
        time = 1500
        show.tick()
        assertEquals(listOf(300.0, 100.0), deck.looks.map { it.ms })
        assertTrue(deck.looks.all { it.moving && it.animation == 0 })
        assertEquals(setOf(100L + shape), show.modelFrames.keys)
        assertTrue(show.animating)
    }

    @Test
    fun a_models_frames_go_with_its_slide() {
        val (show, deck) = open()
        val (first, second) = deck.opened.slides.map { it.id }
        deck.insertModel(first, temp.newFile("walk.glb").path, Box(100f, 100f, 200f, 200f))
        deck.modelAnimations = listOf(ModelAnimation("walk", 400.0))
        deck.answer(arriving(first))
        show.start(first)
        show.tick()
        assertTrue(show.modelFrames.isNotEmpty())
        deck.answer(arriving(second), second)
        show.next()
        assertTrue(show.modelFrames.isEmpty())
        assertFalse(show.animating)
    }

    @Test
    fun a_model_without_an_animation_stands_still() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.insertModel(slide, temp.newFile("cube.glb").path, Box(100f, 100f, 200f, 200f))
        deck.answer(arriving(slide))
        show.start(slide)
        assertFalse(show.animating)
        assertTrue(deck.looks.isEmpty())
    }

    @Test
    fun animations_run_until_their_duration_and_then_rest() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.answer(arriving(slide), duration = 500.0)
        show.start(slide)
        assertTrue(show.animating)
        time = 200
        show.tick()
        assertEquals(200.0, deck.showing.framedAt.last())
        assertTrue(show.animating)
        time = 600
        show.tick()
        assertFalse(show.animating)
    }

    @Test
    fun a_slide_gone_back_to_stands_as_it_ended() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.answer(arriving(slide, forward = false), duration = 500.0)
        show.start(slide)
        assertNull(deck.showing.framedAt.last())
        assertFalse(show.animating)
    }

    @Test
    fun a_slide_with_timings_moves_on_by_itself_after_its_animations() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.showing.answers += standing(arriving(slide), slide, duration = 3000.0, advanceAfter = 1000.0)
        time = 50
        show.start(slide)
        assertEquals(3050L, show.advanceAt)
    }

    @Test
    fun a_press_goes_to_the_shape_under_it_and_elsewhere_clicks_through() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.answer(arriving(slide))
        show.start(slide)
        val top = show.scene!!.content.layers.last { it.origin == LayerOrigin.SLIDE }
        show.press(top.rect.x + 1, top.rect.y + 1)
        assertEquals(ShowOp.Click(LayerOrigin.SLIDE, top.shape, top.rect.x + 1, top.rect.y + 1), deck.showing.asked.last())
        show.press(-5f, -5f)
        assertEquals(ShowOp.ClickThrough, deck.showing.asked.last())
    }

    @Test
    fun a_rehearsal_keeps_the_time_spent_on_each_slide() {
        val (show, deck) = open()
        deck.answer(arriving(1), slide = 1)
        deck.answer(arriving(2), slide = 2)
        show.start(1, rehearse = true)
        time += 3000
        show.next()
        time += 1500
        show.stop()
        assertTrue(show.askKeepTimings)
        var kept = emptyList<Pair<Int, Double>>()
        show.answerKeepTimings { kept = it }
        assertEquals(listOf(1 to 3000.0, 2 to 1500.0), kept)
        assertEquals(ShowOp.Stop, deck.showing.asked.last())
    }

    @Test
    fun the_end_stands_until_one_more_press_leaves() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.answer(arriving(slide))
        show.start(slide)
        deck.answer(ShowMove.End, slide = null)
        show.next()
        assertTrue(show.ended)
        assertTrue(show.running)
        deck.answer(ShowMove.Exit, slide = null)
        show.press(10f, 10f)
        assertEquals(ShowOp.Next, deck.showing.asked.last())
        assertFalse(show.running)
    }

    @Test
    fun a_part_an_animation_moves_is_painted_on_its_own() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        val layer = deck.slide(slide).layers.last()
        val part = """{"type":"paragraphs","from":0,"to":0}"""
        val identity = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        deck.showing.pieces = ShowFrame(
            mapOf(layer.id to listOf(ShowPiece(part, Box(1f, 1f, 10f, 10f), true, 1f, identity, null))),
        )
        deck.answer(arriving(slide))
        show.start(slide)
        assertEquals(listOf(part), deck.showing.paintedParts)
    }

    @Test
    fun a_colour_change_under_way_is_painted_again_as_it_moves() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        val layer = deck.slide(slide).layers.last()
        val identity = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        fun at(progress: String) = ShowFrame(
            mapOf(layer.id to listOf(ShowPiece(null, layer.bounds, true, 1f, identity, null, emphasis = progress))),
        )
        deck.showing.pieces = at("""{"progress":0.2}""")
        deck.answer(arriving(slide), duration = 500.0)
        time = 0
        show.start(slide)
        deck.showing.pieces = at("""{"progress":0.6}""")
        time = 200
        show.tick()
        assertEquals(listOf("""{"progress":0.2}""", """{"progress":0.6}"""), deck.showing.paintedEmphasis)
    }

    @Test
    fun a_link_is_asked_about_and_only_web_and_mail_links_open() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.answer(arriving(slide))
        show.start(slide)
        deck.answer(ShowMove.Url("https://example.org/"))
        show.press(-1f, -1f)
        assertEquals("https://example.org/", show.askUrl)
        assertFalse(openLink(org.robolectric.RuntimeEnvironment.getApplication(), "file:///etc/hosts"))
    }

    @Test
    fun pen_marks_become_ink_only_when_kept() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        val kept = mutableListOf<ShowStroke>()
        fun draw() {
            deck.answer(arriving(slide))
            show.start(slide)
            show.choose(ShowTool.PEN)
            show.mark(1f, 2f, start = true)
            show.mark(3f, 4f, start = false)
            show.lift()
            show.stop()
        }
        draw()
        assertTrue(show.askKeepInk)
        assertTrue(show.running)
        show.answerKeepInk(null)
        assertFalse(show.running)
        assertTrue(kept.isEmpty())
        draw()
        show.answerKeepInk { kept += it }
        assertEquals(listOf(ShowStroke(slide, listOf(1f to 2f, 3f to 4f))), kept.toList())
        assertFalse(show.running)
    }

    @Test
    fun unplugging_the_screen_keeps_the_show() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val deck = FakeSlidesDeck(File(temp.root, "a.pptx"), listOf("One", "Two"))
        val vm = SlidesEditorViewModel(app, { _, _ -> deck }, Dispatchers.Unconfined, Dispatchers.Unconfined)
        vm.start(android.net.Uri.fromFile(temp.newFile("talk.pptx").apply { writeText("as it was") }).toString())
        val deadline = System.currentTimeMillis() + 10_000
        while (vm.opened == null && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        val manager = app.getSystemService(android.hardware.display.DisplayManager::class.java)
        val id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w800dp-h600dp")
        var display by androidx.compose.runtime.mutableStateOf<android.view.Display?>(manager.getDisplay(id))
        val slide = deck.opened.slides.first().id
        deck.answer(arriving(slide))
        vm.show.start(slide, presenter = true)
        compose.setContent { KernTheme { PresenterView(vm, display, 960f, 540f) } }
        compose.waitForIdle()
        org.robolectric.shadows.ShadowDisplayManager.removeDisplay(id)
        display = null
        compose.onNodeWithTag(PRESENTER_TAG).assertExists()
        assertTrue(vm.show.running)
    }

    @Test
    fun a_transition_plays_going_forward_before_the_slide_animates() {
        val (show, deck) = open()
        val (one, two) = deck.opened.slides.map { it.id }
        deck.answer(arriving(one))
        show.start(one)
        val fade = SlideTransition("fade", 700.0)
        deck.showing.answers += standing(ShowMove.Slide(one, two, true), two, duration = 500.0).copy(transition = fade)
        show.next()
        assertEquals(listOf(one to 0, two to 0), deck.showing.stills)
        assertEquals(700.0, show.passing?.duration)
        time = 350
        show.tick()
        assertTrue(show.passing != null)
        time = 701
        show.tick()
        assertNull(show.passing)
        assertTrue(show.animating)
        deck.showing.answers += standing(ShowMove.Slide(two, one, false), one).copy(transition = fade)
        show.previous()
        assertNull(show.passing)
    }

    @Test
    fun a_piece_of_a_transition_carries_the_picture_to_its_place() {
        fun corner(x: Float, y: Float, atX: Float, atY: Float) = floatArrayOf(x, y, atX, atY)
        val slide = androidx.compose.ui.geometry.Size(200f, 100f)
        val picture = androidx.compose.ui.geometry.Size(400f, 200f)
        // The whole picture pushed half a slide to the left.
        val corners = listOf(corner(0f, 0f, -0.5f, 0f), corner(1f, 0f, 0.5f, 0f), corner(1f, 1f, 0.5f, 1f), corner(0f, 1f, -0.5f, 1f))
        val (matrix, _) = pieceShapes(TransitionPiece(true, corners, 1f, 0f), picture, slide).single()
        val point = floatArrayOf(400f, 200f)
        matrix.mapPoints(point)
        assertEquals(100f, point[0], 0.01f)
        assertEquals(100f, point[1], 0.01f)
        // Five corners make three triangles, one of them flat and left out.
        assertEquals(2, pieceShapes(TransitionPiece(true, corners + corner(0f, 0.5f, -0.5f, 0.5f), 1f, 0f), picture, slide).size)
    }

    @Test
    fun a_picked_captions_file_goes_to_the_clip_named_after_the_file() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val deck = FakeSlidesDeck(File(temp.root, "a.pptx"), listOf("One"))
        val vm = SlidesEditorViewModel(app, { _, _ -> deck }, Dispatchers.Unconfined, Dispatchers.Unconfined)
        fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        fun waitFor(done: () -> Boolean) {
            val deadline = System.currentTimeMillis() + 10_000
            while (!done()) {
                check(System.currentTimeMillis() < deadline) { "timed out" }
                idle()
                Thread.sleep(5)
            }
        }
        vm.start(android.net.Uri.fromFile(temp.newFile("talk.pptx").apply { writeText("as it was") }).toString())
        waitFor { vm.opened != null }
        val track = "WEBVTT\n\n00:00.000 --> 00:01.000\nHello"
        val file = temp.newFile("talk.en.vtt").apply { writeText(track) }
        vm.addCaption(7, android.net.Uri.fromFile(file))
        waitFor { deck.captionsAdded.isNotEmpty() }
        assertEquals(listOf(Triple(7, track, "talk.en")), deck.captionsAdded.toList())
    }

    @Test
    fun a_press_on_a_text_box_types_into_it_and_only_a_button_takes_a_press_while_typing() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        val name = Box(100f, 300f, 200f, 40f)
        val greet = Box(100f, 400f, 120f, 60f)
        deck.controls = listOf(
            control(21, ControlKind.TEXT_BOX, "TextBox1", name),
            control(22, ControlKind.COMMAND_BUTTON, "CommandButton1", greet, "Greet me"),
        )
        val kept = mutableListOf<String>()
        show.typable = { true }
        show.typed = { kept += it.stored }
        show.start(slide)
        val asked = { deck.showing.asked.drop(1) }

        show.press(150f, 320f)
        assertNotNull(show.typing)
        show.typing!!.text = "Sam"
        show.press(800f, 100f)
        assertNull(show.typing)
        assertEquals(listOf("Sam"), kept)
        assertEquals(emptyList<ShowOp>(), asked())

        show.press(150f, 320f)
        show.typing!!.text = "Ann"
        show.press(150f, 420f)
        assertEquals(listOf("Sam", "Ann"), kept)
        assertEquals(listOf<ShowOp>(ShowOp.Click(LayerOrigin.SLIDE, 22, 150f, 420f)), asked())
    }

    @Test
    fun a_text_box_of_a_deck_that_cannot_be_changed_takes_a_press_as_any_shape_does() {
        val (show, deck) = open()
        val slide = deck.opened.slides.first().id
        deck.controls = listOf(control(21, ControlKind.TEXT_BOX, "TextBox1", Box(100f, 300f, 200f, 40f)))
        show.start(slide)
        show.press(150f, 320f)
        assertNull(show.typing)
        assertEquals(ShowOp.Click(LayerOrigin.SLIDE, 21, 150f, 320f), deck.showing.asked.last())
    }
}

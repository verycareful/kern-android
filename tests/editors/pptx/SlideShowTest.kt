// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.LayerOrigin
import dev.kern.slidesbridge.ShowFrame
import dev.kern.slidesbridge.ShowMove
import dev.kern.slidesbridge.ShowOp
import dev.kern.slidesbridge.ShowPiece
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlideShowTest {

    @get:Rule
    val temp = TemporaryFolder()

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
}

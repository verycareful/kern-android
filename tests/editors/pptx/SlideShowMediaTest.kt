// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.view.Surface
import dev.kern.slidesbridge.ClipStart
import dev.kern.slidesbridge.MediaEffect
import dev.kern.slidesbridge.ShowClip
import dev.kern.slidesbridge.ShowMove
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlideShowMediaTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val started = mutableListOf<Int>()
    private val released = mutableListOf<Int>()

    /** Players that never get ready, as a clip that is slow to prepare. */
    private val players = ClipPlayers { clip, _, _, _ ->
        started += clip.shape
        object : ClipPlayer {
            override fun toggle() = Unit

            override fun show(surface: Surface?) = Unit

            override fun release() {
                released += clip.shape
            }
        }
    }

    private fun clip(shape: Int, start: ClipStart, across: Boolean = false) =
        ShowClip(shape, "clip $shape", false, true, "audio/mpeg", 10, start = start, acrossSlides = across)

    private fun open(): Pair<SlideShow, FakeSlidesDeck> {
        val deck = FakeSlidesDeck(File(temp.root, "a.pptx"), listOf("One", "Two"))
        val show = SlideShow(CoroutineScope(Dispatchers.Unconfined), { deck }, Dispatchers.Unconfined, { 0L }, players) { throw it }
        return show to deck
    }

    @Test
    fun a_slide_change_never_waits_for_media() {
        val (show, deck) = open()
        val (one, two) = deck.opened.slides.map { it.id }
        deck.showing.slideClips = listOf(clip(1, ClipStart.AUTOMATICALLY), clip(2, ClipStart.AUTOMATICALLY, across = true))
        deck.showing.answers += standing(ShowMove.Slide(null, one, true), one)
        show.start(one)
        deck.showing.slideClips = emptyList()
        deck.showing.answers += standing(ShowMove.Slide(one, two, true), two)
        show.next()
        assertEquals(two, show.scene?.slide)
        assertEquals(listOf(1), released)
        show.stop()
        assertEquals(listOf(1, 2), released)
    }

    @Test
    fun a_clip_starts_on_its_click_and_one_waiting_for_a_press_does_not() {
        val (show, deck) = open()
        val one = deck.opened.slides.first().id
        deck.showing.slideClips = listOf(clip(1, ClipStart.IN_CLICK_SEQUENCE), clip(2, ClipStart.WHEN_CLICKED))
        deck.showing.effects = listOf(
            MediaEffect(shape = 9, media = false, onClick = true, triggered = false),
            MediaEffect(shape = 1, media = true, onClick = true, triggered = false),
        )
        deck.showing.answers += standing(ShowMove.Slide(null, one, true), one)
        show.start(one)
        deck.showing.answers += standing(ShowMove.Step, one, step = 1)
        show.next()
        assertTrue(started.isEmpty())
        deck.showing.answers += standing(ShowMove.Step, one, step = 2)
        show.next()
        assertEquals(listOf(1), started)
        deck.showing.answers += standing(ShowMove.Media(2), one, step = 2)
        show.press(-1f, -1f)
        assertEquals(listOf(1, 2), started)
    }

    @Test
    fun a_clip_is_read_from_the_deck_as_it_plays() {
        val (_, deck) = open()
        val source = DeckMediaSource(deck, 1, clip(1, ClipStart.AUTOMATICALLY))
        val into = ByteArray(8)
        assertEquals(4, source.readAt(6, into, 2, 6))
        assertArrayEquals(byteArrayOf(0, 0, 6, 7, 8, 9, 0, 0), into)
        assertEquals(-1, source.readAt(10, into, 0, 1))
    }
}

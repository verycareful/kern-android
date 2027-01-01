// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.view.Surface
import dev.kern.slidesbridge.ClipStart
import dev.kern.slidesbridge.ShowClip
import dev.kern.slidesbridge.ShowMove
import dev.kern.slidesbridge.SlideEffect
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
            override val position = 0L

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
        fun onClick(shape: Int, kind: String) = SlideEffect(shape, kind, null, true, "onClick", null, null, false)
        deck.showing.listed = listOf(onClick(9, "entrance"), onClick(1, "media"))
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

    @Test
    fun a_clips_caption_tracks_are_read_when_it_plays_and_cycle_to_off() {
        val (show, deck) = open()
        val one = deck.opened.slides.first().id
        deck.showing.slideClips = listOf(clip(1, ClipStart.AUTOMATICALLY).copy(captions = listOf("English", "French")))
        deck.showing.tracks = listOf("WEBVTT\n\n00:00.000 --> 00:02.000\nHello", "WEBVTT\n\n00:00.000 --> 00:02.000\nSalut")
        deck.showing.answers += standing(ShowMove.Slide(null, one, true), one)
        show.start(one)
        val playing = show.media.captioned!!
        assertEquals("Hello", cueAt(playing.tracks[show.media.track], 1000))
        show.media.nextTrack(2)
        assertEquals("Salut", cueAt(playing.tracks[show.media.track], 1000))
        show.media.nextTrack(2)
        assertEquals(-1, show.media.track)
        show.media.nextTrack(2)
        assertEquals(0, show.media.track)
    }

    @Test
    fun webvtt_cues_are_read_without_their_tags_settings_and_notes() {
        val file = "\uFEFFWEBVTT - talk\r\n\r\nNOTE not shown\r\n\r\nSTYLE\r\n::cue { color: red }\r\n\r\n" +
            "intro\r\n00:01.500 --> 00:03.000 align:start\r\n<v Ann><i>Fish</i> &amp; chips\r\nplease\r\n\r\n" +
            "01:00:00.000 --> 01:00:01.000\r\nLater"
        val cues = parseWebVtt(file)
        assertEquals(listOf(Cue(1500, 3000, "Fish & chips\nplease"), Cue(3_600_000, 3_601_000, "Later")), cues)
        assertEquals(null, cueAt(cues, 1499))
        assertEquals("Fish & chips\nplease", cueAt(cues, 1500))
        assertEquals(null, cueAt(cues, 3000))
    }
}

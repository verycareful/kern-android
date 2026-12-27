// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import dev.kern.editors.pptx.SlideShow
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The show's requests sent to the engine itself. Skipped like [KernkraftDeckEngineTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlideShowEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun fresh(): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new.pptx")
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy")
    }

    @Test
    fun the_last_click_ends_on_a_black_slide_then_leaves() {
        fresh().use { deck ->
            val show = SlideShow(CoroutineScope(Dispatchers.Unconfined), { deck }, Dispatchers.Unconfined, { 0L }) { throw it }
            show.resize(1f)
            show.start(null)
            assertEquals(deck.opened.slides.first().id, show.scene?.slide)
            assertTrue(show.pictures.isNotEmpty())
            show.blank(white = true)
            assertEquals(true, show.standing?.blank)
            show.next()
            show.next()
            assertTrue(show.ended)
            show.next()
            assertFalse(show.running)
            assertTrue(deck.customShows(deck.opened.slides.first().id).isEmpty())
        }
    }

    @Test
    fun animations_and_transitions_are_set_and_played() {
        fresh().use { deck ->
            val one = deck.opened.slides.first().id
            val two = deck.edit(listOf(SlideEdit.Slides(SlideOp.Duplicate(listOf(one))))).slides!!.last().id
            fun on(slide: Int, op: TimingOp) = deck.edit(listOf(SlideEdit.Timing(slide, op)))
            val shape = deck.edit(listOf(SlideEdit.Objects(two, ObjectOp.InsertShape("rect", Box(100f, 100f, 300f, 200f))))).shapes.single()
            on(two, TimingOp.Add(shape, "entrance", "fade"))
            on(two, TimingOp.Add(shape, "emphasis", "spin"))
            on(two, TimingOp.Add(shape, "path", "custom", "afterPrevious"))
            on(two, TimingOp.Path(2, "M 0 0 L 0.25 0 E"))
            on(two, TimingOp.Duration(0, 800.0))
            on(two, TimingOp.Delay(0, 100.0))
            on(two, TimingOp.Start(1, "withPrevious"))
            on(two, TimingOp.Reorder(1, 0))
            on(two, TimingOp.Remove(0))
            assertEquals(2, deck.effects(two).size)
            on(two, TimingOp.Transition("fade", 700.0))
            assertEquals("fade", deck.transition(two).kind)
            assertTrue(deck.transitionFrame(two, 350.0).pieces.isNotEmpty())
            on(two, TimingOp.ApplyToAll)
            assertEquals("fade", deck.transition(one).kind)

            val into = ByteBuffer.allocateDirect(320 * 200 * 4)
            assertEquals(320, deck.still(two, 0, 320, 1, into).width)
            assertEquals(320, deck.morphPicture(one, two, 100.0, 320, 2, into).width)

            val standing = deck.show(ShowOp.Start(two))
            val moving = deck.frame(two, 1, 400.0, emptyList()).layers.values.flatten()
            assertTrue(standing.clicks > 0)
            assertTrue(moving.isNotEmpty())
            assertTrue(deck.clips(two).isEmpty())
            deck.show(ShowOp.Stop)
        }
    }
}

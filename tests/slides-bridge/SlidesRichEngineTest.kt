// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Comments, SmartArt, charts, equations, ink and designs, sent to the engine itself: a request it cannot read, or an
 * answer the bridge cannot read, fails here. Skipped like [KernkraftDeckEngineTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesRichEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun fresh(): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new.pptx")
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy")
    }

    private val KernkraftDeck.first get() = opened.slides.first().id

    private val box = Box(100f, 100f, 500f, 300f)

    private fun KernkraftDeck.insert(op: ObjectOp) = edit(listOf(SlideEdit.Objects(first, op))).shapes.single()

    @Test
    fun smartart_is_inserted_and_the_text_pane_follows_each_change() {
        fresh().use { deck ->
            val slide = deck.first
            val gallery = deck.diagramGallery()
            assertTrue(gallery.layouts.size >= 24)
            val shape = deck.insert(ObjectOp.InsertDiagram(gallery.layouts.first().id, box))
            assertEquals("diagram", deck.slide(slide).layers.single { it.origin == LayerOrigin.SLIDE && it.shape == shape }.kind)
            fun change(op: DiagramOp) = deck.edit(listOf(SlideEdit.Diagram(slide, shape, op)))
            fun items() = deck.diagram(slide, shape).items
            val first = items().first().id
            val before = items().size
            change(DiagramOp.SetText(first, "Plan"))
            change(DiagramOp.Add(first, ItemPlace.AFTER, "Build"))
            assertEquals(listOf("Plan", "Build"), items().take(2).map { it.text })
            val added = items()[1].id
            change(DiagramOp.Demote(added))
            assertEquals("Build", items().first().children.last().text)
            change(DiagramOp.Promote(added))
            change(DiagramOp.Move(added, -1))
            assertEquals("Build", items().first().text)
            change(DiagramOp.Remove(added))
            assertEquals(before, items().size)
            change(DiagramOp.Add(null, ItemPlace.AFTER, "End"))
            change(DiagramOp.Reverse)
            change(DiagramOp.SetLayout(gallery.layouts[1].id))
            change(DiagramOp.SetColours(gallery.colours.last().id))
            change(DiagramOp.SetStyle(gallery.styles.last().id))
            assertEquals(gallery.layouts[1].id, deck.diagram(slide, shape).layout)
            change(DiagramOp.ToShapes)
        }
    }

    @Test
    fun comments_are_added_answered_resolved_and_read_back() {
        fresh().use { deck ->
            val slide = deck.first
            val added = deck.edit(listOf(SlideEdit.Comment(slide, CommentOp.Add("Sam", "Check this"))))
            assertEquals(listOf(slide), added.comments)
            val id = deck.comments(slide).comments.single().id
            deck.edit(listOf(SlideEdit.Comment(slide, CommentOp.Reply(id, "Ada", "Done"))))
            deck.edit(listOf(SlideEdit.Comment(slide, CommentOp.Edit(id, "Check this again"))))
            val threads = deck.comments(slide)
            if (!threads.classic) deck.edit(listOf(SlideEdit.Comment(slide, CommentOp.Resolve(id, true))))
            val read = deck.comments(slide).comments.single()
            assertEquals("Check this again", read.text)
            assertEquals("Ada", read.replies.single().author)
            assertEquals(!threads.classic, read.resolved)
            deck.edit(listOf(SlideEdit.Comment(slide, CommentOp.Delete(id))))
            assertTrue(deck.comments(slide).comments.isEmpty())
        }
    }
}

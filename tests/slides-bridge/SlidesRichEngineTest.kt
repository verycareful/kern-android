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
    fun a_data_grid_edit_is_one_undo_step() {
        fresh().use { deck ->
            val slide = deck.first
            val shape = deck.insert(ObjectOp.InsertChart("column", ChartStacking.NONE, box))
            fun change(op: ChartOp) = deck.edit(listOf(SlideEdit.Chart(slide, shape, op)))
            val before = deck.chartData(slide, shape).cells
            change(ChartOp.SetCell("B2", 99.5))
            assertEquals(99.5, deck.chartData(slide, shape).cells[1][1])
            deck.undo()
            assertEquals(before, deck.chartData(slide, shape).cells)
            change(ChartOp.SetCell("A2", "North"))
            change(ChartOp.SetCell("B3", null))
            change(ChartOp.SetRange("${deck.chartData(slide, shape).sheet}!A1:B3"))
            change(ChartOp.SwitchRowsColumns)
            change(ChartOp.SetKind("line", ChartStacking.STACKED))
            change(ChartOp.SetStyle(7))
            change(ChartOp.Title("Plan"))
            change(ChartOp.Title(null))
            LegendPlace.entries.forEach { change(ChartOp.Legend(it)) }
            change(ChartOp.Legend(null))
            change(ChartOp.DataLabels(true))
            change(ChartOp.Gridlines(false))
            change(ChartOp.AxisTitle(true, "Units"))
            change(ChartOp.AxisTitle(false, null))
            listOf("waterfall", "treemap", "sunburst", "histogram", "pareto", "boxWhisker", "funnel").forEach {
                deck.insert(ObjectOp.InsertChart(it, ChartStacking.NONE, box))
            }
        }
    }

    @Test
    fun an_equation_is_written_read_back_and_rewritten_and_one_that_does_not_parse_is_refused() {
        fresh().use { deck ->
            val target = Target(deck.first, deck.insert(ObjectOp.InsertTextBox(box)))
            val at = Position(0, 0)
            deck.edit(listOf(SlideEdit.PutEquation(target, at, "x^2+1", display = false, new = true)))
            assertEquals("x^2+1", deck.equations(target).single().linear)
            deck.edit(listOf(SlideEdit.PutEquation(target, at, "a/b", display = true, new = false)))
            assertTrue(deck.equations(target).single().display)
            val refused = runCatching { deck.edit(listOf(SlideEdit.PutEquation(target, at, "a)", display = false, new = false))) }
            assertEquals(EngineNames.BAD_VALUE, (refused.exceptionOrNull() as SlidesException).kind)
        }
    }

    @Test
    fun a_stroke_is_drawn_as_ink_and_erased() {
        fresh().use { deck ->
            val slide = deck.first
            fun ink() = deck.slide(slide).layers.filter { it.kind == "ink" }
            val points = listOf(InkPoint(100f, 100f, 0.2f), InkPoint(200f, 120f, 0.9f), InkPoint(300f, 100f))
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.AddStroke(points, "E53935", 3f, false))))
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.AddStroke(listOf(InkPoint(100f, 300f), InkPoint(300f, 300f)), "FDD835", 12f, true))))
            val drawn = ink().size
            assertTrue(drawn >= 1)
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.EraseStroke(listOf(200f to 120f), 6f, true))))
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.EraseStroke(listOf(200f to 300f), 6f, false))))
            deck.undo()
            deck.undo()
            assertEquals(drawn, ink().size)
        }
    }

    @Test
    fun masters_layouts_themes_and_headers_are_read_and_changed() {
        fresh().use { deck ->
            val master = deck.design().single()
            fun design(op: DesignOp) = deck.edit(listOf(SlideEdit.Design(op)))
            assertTrue(design(DesignOp.AddLayout(master.page, "Mine")).design)
            val added = deck.design().single().layouts.single { it.name == "Mine" }
            design(DesignOp.Rename(added.page, "Ours"))
            design(DesignOp.AddPlaceholder(added.page, "body", box))
            assertTrue(deck.slide(added.page).layers.isNotEmpty())
            design(DesignOp.Delete(added.page))
            assertTrue(deck.design().single().layouts.none { it.name == "Ours" })
            design(DesignOp.SetColour(master.page, "accent1", "112233"))
            design(DesignOp.SetFonts(master.page, "Caladea", "Carlito"))
            val read = deck.design().single()
            assertEquals("112233", read.colours.single { it.first == "accent1" }.second)
            assertEquals("Caladea", read.heading)
            design(DesignOp.ApplyTheme(master.page, deck.deckThemes().last().name))
            design(DesignOp.AddMaster(master.page))
            assertEquals(2, deck.design().size)
            val slide = deck.first
            val settings = HeaderFooter(DateText.Auto("datetime1"), number = true, footer = "Draft", hideOnTitle = false)
            deck.edit(listOf(SlideEdit.Slides(SlideOp.SetHeaderFooter(listOf(slide), settings))))
            assertEquals(settings, deck.headerFooter(slide).slide)
            deck.edit(listOf(SlideEdit.Slides(SlideOp.SetHeaderFooter(null, HeaderFooter(DateText.Fixed("May"))))))
            assertEquals(DateText.Fixed("May"), deck.headerFooter(slide).slide.date)
            deck.edit(listOf(SlideEdit.Slides(SlideOp.SetNotesHeaderFooter(HeaderFooter(header = "Notes")))))
            assertEquals("Notes", deck.headerFooter(slide).notes.header)
        }
    }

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

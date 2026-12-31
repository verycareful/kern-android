// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import android.graphics.Bitmap
import dev.kern.editors.pptx.textOf
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * Every object, slide, table and text change the editor makes, sent to the engine itself: a request it cannot read, or
 * one that does not do what the editor takes it to do, fails here. Skipped like [KernkraftDeckEngineTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KernkraftDeckObjectsEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private var made = 0

    private fun fresh(theme: (List<DeckTheme>) -> DeckTheme = { it.first() }): Pair<KernkraftDeck, File> {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(File(temp.root, "painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new-${made++}.pptx")
        KernkraftDeck.newDeck(theme(KernkraftDeck.themes()).name, 960f, 540f, file.path)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy") to file
    }

    private fun KernkraftDeck.objectsOn(slide: Int, op: ObjectOp) = edit(listOf(SlideEdit.Objects(slide, op)))

    private fun KernkraftDeck.make(slide: Int, op: ObjectOp) = objectsOn(slide, op).shapes.single()

    private fun KernkraftDeck.shapesOn(slide: Int) = objects(slide).map { it.shape }

    private fun KernkraftDeck.layer(slide: Int, shape: Int) =
        slide(slide).layers.single { it.origin == LayerOrigin.SLIDE && it.shape == shape }

    private val box = Box(100f, 100f, 200f, 100f)

    @Test
    fun new_decks_come_in_each_theme_and_open() {
        assumeTrue(KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val themes = KernkraftDeck.themes()
        assertTrue(themes.size >= 8)
        for (theme in themes) {
            val file = File(temp.root, "${theme.name}.pptx")
            KernkraftDeck.newDeck(theme.name, 720f, 540f, file.path)
            KernkraftDeck.open(file.path).use {
                assertEquals(1, it.opened.slides.size)
                assertEquals(720f, it.opened.width, 0.5f)
            }
        }
    }

    @Test
    fun a_joined_line_follows_its_objects_and_a_preset_becomes_points() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val from = deck.make(slide, ObjectOp.InsertShape("rect", box))
            val to = deck.make(slide, ObjectOp.InsertShape("rect", box.copy(x = 500f)))
            assertEquals(4, deck.details(slide, from).connections.size)
            val line = deck.make(slide, ObjectOp.InsertJoined("straightConnector1", Joint(from, 3), Joint(to, 1)))
            val before = deck.layer(slide, line).rect
            deck.objectsOn(slide, ObjectOp.Move(listOf(to), 0f, 100f))
            assertNotEquals(before, deck.layer(slide, line).rect)
            fun ends() = deck.details(slide, line).connector!!
            assertEquals(Joint(from, 3), ends().from)
            assertEquals(Joint(to, 1), ends().to)
            deck.objectsOn(slide, ObjectOp.SetConnectorEnds(line, null, ConnectorEnd.At(700f, 500f)))
            assertNull(ends().to)
            assertEquals(700f, ends().ends[1].first, 0.5f)
            assertEquals(500f, ends().ends[1].second, 0.5f)
            deck.objectsOn(slide, ObjectOp.SetConnectorEnds(line, ConnectorEnd.Site(Joint(to, 0)), null))
            assertEquals(Joint(to, 0), ends().from)
            // One that nothing is joined to: the engine drops the sites of a shape it turns into points.
            val alone = deck.make(slide, ObjectOp.InsertShape("rect", box.copy(y = 300f)))
            assertTrue(deck.details(slide, alone).points.isEmpty())
            deck.objectsOn(slide, ObjectOp.MakeFreeform(alone))
            assertTrue(deck.details(slide, alone).points.isNotEmpty())
        }
    }

    @Test
    fun an_svg_is_put_in_as_a_picture() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val svg = File.createTempFile("drawing", ".svg").apply {
                writeText("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="10" height="10"/></svg>""")
            }
            val made = deck.insertPicture(slide, svg.path, box).shapes.single()
            assertEquals("picture", deck.layer(slide, made).kind)
        }
    }

    @Test
    fun every_shape_the_app_offers_can_be_put_in() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val presets = dev.kern.editors.pptx.SHAPE_GROUPS.flatMap { group -> group.shapes.map { it.first } }
            val refused = presets.filter { runCatching { deck.make(slide, ObjectOp.InsertShape(it, box)) }.isFailure }
            assertEquals(emptyList<String>(), refused)
        }
    }

    @Test
    fun a_section_is_added_renamed_and_removed() {
        fresh().first.use { deck ->
            val first = deck.opened.slides.first().id
            val second = deck.edit(listOf(SlideEdit.Slides(SlideOp.Add(1, deck.layouts().first().id)))).slides!!.last().id
            fun set(name: String?) = deck.edit(listOf(SlideEdit.Slides(SlideOp.SetSection(second, name)))).sections!!
            assertEquals("Method", set("Method").single { it.slides.first() == second }.name)
            assertEquals("Results", set("Results").single { it.slides.first() == second }.name)
            val left = set(null)
            assertTrue(left.none { it.slides.firstOrNull() == second })
            assertTrue(left.all { first in it.slides && second in it.slides })
        }
    }

    @Test
    fun objects_are_inserted_arranged_and_styled() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val shape = deck.make(slide, ObjectOp.InsertShape("roundRect", box))
            val other = deck.make(slide, ObjectOp.InsertShape("ellipse", box.copy(x = 400f)))
            val line = deck.make(slide, ObjectOp.InsertConnector("straightConnector1", 10f to 10f, 200f to 10f))
            val text = deck.make(slide, ObjectOp.InsertTextBox(box.copy(y = 300f)))
            assertEquals(listOf(""), deck.paragraphs(Target(slide, text)))

            deck.objectsOn(slide, ObjectOp.Move(listOf(shape), 10f, 20f))
            assertEquals(110f, deck.layer(slide, shape).rect.x, 0.5f)
            deck.objectsOn(slide, ObjectOp.Resize(shape, Box(50f, 60f, 300f, 120f)))
            assertEquals(300f, deck.layer(slide, shape).rect.width, 0.5f)
            deck.objectsOn(slide, ObjectOp.Rotate(listOf(shape), 90f))
            assertEquals(90f, deck.layer(slide, shape).rotation, 0.5f)
            deck.objectsOn(slide, ObjectOp.Flip(listOf(shape), horizontal = true))
            assertTrue(deck.layer(slide, shape).flipHorizontal)

            val red = NewFill.Solid(ColourRef.Rgb("E53935"), 0.25)
            deck.objectsOn(slide, ObjectOp.SetFill(listOf(shape), red))
            deck.details(slide, shape).fill!!.colour!!.let {
                assertEquals(0xE53935, it.rgb)
                assertEquals(0.25f, it.transparency, 0.01f)
            }
            deck.objectsOn(slide, ObjectOp.SetFill(listOf(shape), NewFill.Gradient(listOf(0.0 to ColourRef.Theme("accent1"), 1.0 to ColourRef.Rgb("FFFFFF")), 90.0)))
            assertEquals("gradient", deck.details(slide, shape).fill?.kind)
            deck.objectsOn(slide, ObjectOp.SetFill(listOf(shape), NewFill.Pattern("wdUpDiag", ColourRef.Rgb("000000"), ColourRef.Rgb("FFFFFF"))))
            assertEquals("pattern", deck.details(slide, shape).fill?.kind)
            deck.objectsOn(slide, ObjectOp.SetFill(listOf(shape), NewFill.None))
            assertEquals("none", deck.details(slide, shape).fill?.kind)
            deck.objectsOn(slide, ObjectOp.SetFill(listOf(shape), NewFill.Inherited))

            deck.objectsOn(slide, ObjectOp.SetLine(listOf(line), NewLine(NewFill.Solid(ColourRef.Rgb("000000")), 3.0, "dash", "oval", "triangle")))
            val drawn = deck.details(slide, line).line!!
            assertEquals(listOf("dash", "oval", "triangle"), listOf(drawn.dash, drawn.start, drawn.end))
            assertEquals(3f, drawn.width, 0.01f)

            val shadow = NewShadow(ColourRef.Rgb("000000"), 0.6, 4.0, 3.0, 45.0)
            deck.objectsOn(slide, ObjectOp.SetEffects(listOf(shape), NewEffects(shadow, ColourRef.Rgb("FF0000") to 8.0, 5.0, true)))
            val effects = deck.details(slide, shape).effects!!
            assertNotNull(effects.shadow)
            assertEquals(8f, effects.glow!!.second, 0.1f)
            assertEquals(5f, effects.softEdge!!, 0.1f)
            assertTrue(effects.reflection)

            deck.objectsOn(slide, ObjectOp.SetTextBox(listOf(text), TextBoxChange(TextAnchor.BOTTOM, false, TextDirection.VERTICAL, 2, TextFit.SHRINK)))
            assertEquals(TextBoxDetails(TextAnchor.BOTTOM, false, TextDirection.VERTICAL, 2, TextFit.SHRINK), deck.details(slide, text).textBox)

            deck.objectsOn(slide, ObjectOp.SetAlt(shape, "A title", "What it shows"))
            deck.details(slide, shape).let { assertEquals("A title" to "What it shows", it.title to it.description) }

            val handles = deck.details(slide, shape).handles
            assertTrue(handles.isNotEmpty())
            deck.objectsOn(slide, ObjectOp.DragHandle(shape, 0, 60f, 0f))
            assertNotEquals(handles, deck.details(slide, shape).handles)

            assertTrue(deck.guides(slide, listOf(shape)).any { it.vertical })

            for (depth in Depth.entries) deck.objectsOn(slide, ObjectOp.Order(listOf(shape), depth))
            for (edge in Edge.entries) deck.objectsOn(slide, ObjectOp.Align(listOf(shape, other), edge, toSlide = false))
            deck.objectsOn(slide, ObjectOp.Distribute(listOf(shape, other, text), across = true, toSlide = false))

            val group = deck.make(slide, ObjectOp.Group(listOf(shape, other)))
            assertEquals(group, deck.objects(slide).first { it.shape == shape }.group)
            deck.objectsOn(slide, ObjectOp.Ungroup(group))
            assertNull(deck.objects(slide).first { it.shape == shape }.group)

            deck.objectsOn(slide, ObjectOp.SetHidden(listOf(other), true))
            assertTrue(deck.objects(slide).first { it.shape == other }.hidden)

            deck.copyObjects(slide, listOf(shape))
            val pasted = deck.edit(listOf(SlideEdit.Paste(slide, 10f to 10f))).shapes.single()
            assertTrue(pasted in deck.shapesOn(slide))

            val first = deck.make(slide, ObjectOp.InsertShape("rect", box))
            val second = deck.make(slide, ObjectOp.InsertShape("rect", box.copy(x = 150f)))
            assertTrue(deck.objectsOn(slide, ObjectOp.Merge(listOf(first, second), MergeKind.UNION)).shapes.isNotEmpty())

            deck.objectsOn(slide, ObjectOp.Delete(listOf(line)))
            assertFalse(line in deck.shapesOn(slide))
        }
    }

    @Test
    fun tables_are_inserted_and_changed() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val table = deck.make(slide, ObjectOp.InsertTable(2, 3, Box(50f, 50f, 600f, 60f)))
            fun size() = deck.details(slide, table).table!!
            fun change(op: TableOp) = deck.objectsOn(slide, ObjectOp.Table(table, op))
            assertEquals(2 to 3, size().rows to size().columns)
            change(TableOp.InsertRows(2))
            change(TableOp.InsertColumns(0))
            assertEquals(3 to 4, size().rows to size().columns)
            change(TableOp.DeleteRows(0))
            change(TableOp.DeleteColumns(0))
            assertEquals(2 to 3, size().rows to size().columns)
            change(TableOp.Merge(Cells(0, 0, 1, 2)))
            assertEquals(listOf(MergedCell(0, 0, 1, 2)), size().merged)
            change(TableOp.Split(0, 0, 1, 1))
            assertTrue(size().merged.isEmpty())
            val all = Cells(0, 0, 2, 3)
            change(TableOp.Borders(all, NewLine(NewFill.Solid(ColourRef.Rgb("000000")), 1.0)))
            change(TableOp.CellFill(all, NewFill.Solid(ColourRef.Rgb("43A047"))))
            change(TableOp.Style("{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}", TableStyleOptions(firstRow = true, bandedRows = true)))
            val cell = Target(slide, table, 1 to 2)
            deck.insertText(cell, Position(0, 0), Position(0, 0), "Last")
            assertEquals(listOf("Last"), deck.paragraphs(cell))
            change(TableOp.CellText(all, margin = 4.0, anchor = TextAnchor.MIDDLE, direction = TextDirection.VERTICAL))
            change(TableOp.ResizeColumn(0, 72.0))
            change(TableOp.ResizeRow(1, 40.0))
            assertEquals(72f, size().columnWidths[0], 0.5f)
            assertEquals(40f, size().rowHeights[1], 0.5f)
            change(TableOp.Paste(1, 2, "a\tb\nc\td"))
            assertEquals(3 to 4, size().rows to size().columns)
            assertEquals(listOf("d"), deck.paragraphs(Target(slide, table, 2 to 3)))
        }
    }

    @Test
    fun a_picture_is_inserted_and_changed() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val file = temp.newFile("photo.png")
            val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1E88E5.toInt()) }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val made = deck.insertPicture(slide, file.path, box)
            val picture = made.shapes.single()
            assertEquals("picture", deck.layer(slide, picture).kind)
            fun change(change: PictureChange) = deck.objectsOn(slide, ObjectOp.SetPicture(picture, change))
            change(PictureChange.Crop(0.1, 0.0, 0.1, 0.0))
            assertEquals(box.width * 0.8f, deck.layer(slide, picture).rect.width, 0.5f)
            change(PictureChange.Light(0.2, -0.2))
            change(PictureChange.Transparency(0.5))
            for (tone in Recolour.entries) change(PictureChange.Colours(tone))
            deck.objectsOn(slide, ObjectOp.CompressPictures(listOf(picture), 96))
        }
    }

    @Test
    fun slides_are_added_moved_copied_and_noted() {
        fresh().first.use { deck ->
            val first = deck.opened.slides.first().id
            val layouts = deck.layouts()
            assertTrue(layouts.isNotEmpty())
            fun slides(op: SlideOp) = deck.edit(listOf(SlideEdit.Slides(op)))
            val added = slides(SlideOp.Add(1, layouts.last().id)).slides!!
            val second = added[1].id
            assertEquals(3, slides(SlideOp.Duplicate(listOf(second))).slides!!.size)
            slides(SlideOp.ChangeLayout(listOf(second), layouts.first().id))
            slides(SlideOp.Reset(listOf(second)))
            assertEquals(second, slides(SlideOp.Move(listOf(second), 0)).slides!!.first().id)
            assertTrue(slides(SlideOp.Hide(listOf(second), true)).slides!!.first().hidden)
            slides(SlideOp.SetNotes(first, "One\nTwo"))
            assertEquals("One\nTwo", deck.slide(first).notes)
            slides(SlideOp.SetBackground(listOf(first), NewFill.Solid(ColourRef.Rgb("000000"))))
            slides(SlideOp.SetBackground(listOf(first), null))
            assertEquals(720f to 540f, slides(SlideOp.SetSize(720f, 540f, scale = true)).size)
            deck.copySlides(listOf(first))
            assertEquals(4, deck.edit(listOf(SlideEdit.PasteSlides(3, keepLook = false))).slides!!.size)
            assertEquals(2, slides(SlideOp.Delete(listOf(second, first))).slides!!.size)
        }
    }

    @Test
    fun paragraphs_take_lists_levels_links_and_copied_formatting() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val text = Target(slide, deck.make(slide, ObjectOp.InsertTextBox(box)))
            val start = Position(0, 0)
            deck.insertText(text, start, start, "Kern slides")
            val end = Position(0, 4)
            fun change(edit: SlideEdit) = deck.edit(listOf(edit))
            change(SlideEdit.Bullets(text, start, end, ListChoice.Bullet('•')))
            change(SlideEdit.Bullets(text, start, end, ListChoice.Numbered("arabicPeriod")))
            change(SlideEdit.Bullets(text, start, end, ListChoice.None))
            change(SlideEdit.Level(text, start, end, 2))
            assertEquals(2, deck.style(text, start, end).level)
            change(SlideEdit.Strike(text, start, end, true))
            assertEquals(Toggle.ON, deck.style(text, start, end).strike)
            change(SlideEdit.Link(text, start, end, LinkChoice.Url("https://example.org")))
            change(SlideEdit.Link(text, start, end, LinkChoice.Slide(slide)))
            change(SlideEdit.Link(text, start, end, null))
            deck.copyStyle(text, start, end)
            change(SlideEdit.PasteStyle(text, Position(0, 5), Position(0, 11)))
            assertEquals(Toggle.ON, deck.style(text, Position(0, 5), Position(0, 11)).strike)
            deck.edit(listOf(SlideEdit.ReplaceText(text, start, end, "Core"), SlideEdit.ReplaceText(text, Position(0, 5), Position(0, 11), "decks")), "Replace all")
            assertEquals(listOf("Core decks"), deck.paragraphs(text))
            deck.undo()
            assertEquals(listOf("Kern slides"), deck.paragraphs(text))
        }
    }

    @Test
    fun text_takes_a_font_a_highlight_capitals_spacing_and_a_direction() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val text = Target(slide, deck.make(slide, ObjectOp.InsertTextBox(box)))
            val start = Position(0, 0)
            val end = Position(0, 4)
            deck.insertText(text, start, start, "Kern")
            val changes = RunChange(
                typeface = "Arial",
                highlight = TextHighlight.Of("FFFF00"),
                baseline = 30.0,
                caps = TextCaps.SMALL,
                spacing = 1.0,
            )
            deck.setRunStyle(text, start, end, changes)
            deck.setRunStyle(text, start, end, RunChange(highlight = TextHighlight.None, caps = TextCaps.NONE))
            val dressed = RunChange(
                underlineStyle = "wavy",
                underlineColour = TextHighlight.Of("FF0000"),
                doubleStrike = true,
                outline = TextHighlight.Of("000000"),
                effects = NewEffects(glow = ColourRef.Rgb("43A047") to 8.0, reflection = true),
            )
            deck.setRunStyle(text, start, end, dressed)
            assertEquals("wavy", deck.style(text, start, end).underlineStyle)
            assertEquals("double", deck.style(text, start, end).strikeStyle)
            deck.setRunStyle(text, start, end, RunChange(underlineColour = TextHighlight.None, outline = TextHighlight.None))
            val paragraph = ParagraphChange(rtl = true, line = Spacing.Percent(150.0), before = Spacing.Points(6.0))
            deck.edit(listOf(SlideEdit.Paragraph(text, start, end, paragraph)))
            val style = deck.style(text, start, end)
            assertEquals("Arial", style.typeface)
            assertEquals(30.0, style.baseline!!, 0.0)
        }
    }

    @Test
    fun a_shape_is_changed_into_another_preset() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val shape = deck.make(slide, ObjectOp.InsertShape("rect", box))
            deck.objectsOn(slide, ObjectOp.SetShape(shape, "heart"))
            val photo = temp.newFile("dot.png")
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(deck.details(slide, shape).points.isEmpty())
            val picture = deck.insertPicture(slide, photo.path, box).shapes.single()
            deck.objectsOn(slide, ObjectOp.SetShape(picture, "ellipse"))
        }
    }

    @Test
    fun custom_shows_are_made_changed_and_removed_and_rehearsed_times_kept() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            fun change(edit: SlideEdit) = deck.edit(listOf(edit))
            change(SlideEdit.CustomShows(CustomShowOp.Add("Short", listOf(slide))))
            val made = deck.customShows(slide).single()
            assertEquals("Short", made.name)
            change(SlideEdit.CustomShows(CustomShowOp.Rename(made.id, "Long")))
            change(SlideEdit.CustomShows(CustomShowOp.SetSlides(made.id, listOf(slide, slide))))
            assertEquals("Long", deck.customShows(slide).single().name)
            change(SlideEdit.CustomShows(CustomShowOp.Remove(made.id)))
            assertTrue(deck.customShows(slide).isEmpty())
            change(SlideEdit.Rehearsed(listOf(slide to 2500.0)))
        }
    }

    @Test
    fun a_slide_copied_in_one_deck_is_pasted_into_another() {
        fresh().first.use { from ->
            val slide = from.opened.slides.first().id
            val box = from.make(slide, ObjectOp.InsertTextBox(box))
            from.insertText(Target(slide, box), Position(0, 0), Position(0, 0), "Carried")
            from.copySlides(listOf(slide))
        }
        fresh().first.use { to ->
            val slides = to.edit(listOf(SlideEdit.PasteSlides(1, keepLook = false))).slides!!
            assertEquals(2, slides.size)
            val pasted = slides[1].id
            val texts = to.objects(pasted).flatMap { to.paragraphs(Target(pasted, it.shape)) }
            assertTrue("Carried" in texts)
        }
    }

    @Test
    fun tab_stops_picture_bullets_and_picture_fills_are_made() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val shape = deck.make(slide, ObjectOp.InsertShape("rect", box))
            val text = Target(slide, deck.make(slide, ObjectOp.InsertTextBox(box)))
            val start = Position(0, 0)
            deck.insertText(text, start, start, "a\tb")
            val stops = listOf(TabStop(72.0, TabAlign.LEFT), TabStop(144.0, TabAlign.DECIMAL))
            deck.edit(listOf(SlideEdit.Paragraph(text, start, start, ParagraphChange(tabs = stops))))
            assertEquals(stops, deck.style(text, start, start).tabs)
            val dot = temp.newFile("dot.png")
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            dot.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            deck.pictureBullet(text, start, start, dot.path)
            deck.pictureFill(slide, listOf(shape), dot.path, tile = false)
            deck.pictureFill(slide, emptyList(), dot.path, tile = true)
            deck.objectsOn(slide, ObjectOp.SetEffects(listOf(shape), NewEffects(blur = 4.0)))
            assertEquals(4f, deck.details(slide, shape).effects!!.blur!!, 0.01f)
            deck.objectsOn(slide, ObjectOp.SetTextBox(listOf(text.shape), TextBoxChange(warp = "textArchUp")))
            assertEquals("textArchUp", deck.details(slide, text.shape).textBox!!.warp)
        }
    }

    @Test
    fun a_clip_is_embedded_and_told_how_to_play() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val sound = temp.newFile("tone.mp3").apply { writeBytes(byteArrayOf(0x49, 0x44, 0x33, 4, 0, 0, 0, 0, 0, 0)) }
            val clip = deck.insertMedia(slide, sound.path, null, box).shapes.single()
            val change = MediaChange(trim = 100.0 to 200.0, volume = 0.5, start = ClipStart.AUTOMATICALLY, loop = true)
            deck.objectsOn(slide, ObjectOp.SetMedia(clip, change))
            val made = deck.clips(slide).single { it.shape == clip }
            assertEquals(100.0 to 200.0, made.trimStart to made.trimEnd)
            assertEquals(0.5, made.volume, 0.001)
            assertEquals(ClipStart.AUTOMATICALLY, made.start)
            assertTrue(made.loop)
        }
    }

    @Test
    fun replaced_text_keeps_its_look_and_every_body_is_found() {
        fresh().first.use { deck ->
            val slide = deck.opened.slides.first().id
            val box = deck.make(slide, ObjectOp.InsertTextBox(box))
            val text = Target(slide, box)
            val start = Position(0, 0)
            deck.insertText(text, start, start, "The cat")
            deck.setRunStyle(text, Position(0, 4), Position(0, 7), RunChange(bold = true))
            deck.edit(listOf(SlideEdit.ReplaceText(text, Position(0, 4), Position(0, 7), "owl")))
            assertEquals(listOf("The owl"), deck.paragraphs(text))
            assertEquals(Toggle.ON, deck.style(text, Position(0, 4), Position(0, 7)).bold)
            assertEquals(Toggle.OFF, deck.style(text, start, Position(0, 3)).bold)

            val table = deck.make(slide, ObjectOp.InsertTable(2, 2, Box(50f, 300f, 400f, 60f)))
            val cell = Target(slide, table, 1 to 1)
            deck.insertText(cell, start, start, "owl in a cell")
            val group = deck.make(slide, ObjectOp.InsertShape("rect", this.box.copy(x = 500f)))
            val other = deck.make(slide, ObjectOp.InsertShape("rect", this.box.copy(x = 700f)))
            deck.insertText(Target(slide, group), start, start, "grouped owl")
            deck.make(slide, ObjectOp.Group(listOf(group, other)))
            val found = deck.textOf(listOf(slide)).map { it.second }
            assertTrue(found.containsAll(listOf("The owl", "owl in a cell", "grouped owl")))
        }
    }
}

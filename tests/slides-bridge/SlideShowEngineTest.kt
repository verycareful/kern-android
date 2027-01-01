// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import dev.kern.editors.pptx.SlideShow
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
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
            val other = deck.edit(listOf(SlideEdit.Objects(two, ObjectOp.InsertShape("ellipse", Box(0f, 0f, 50f, 50f))))).shapes.single()
            deck.insertText(Target(two, shape), Position(0, 0), Position(0, 0), "Point")
            on(two, TimingOp.Add(shape, "entrance", "wedge", byParagraph = true))
            on(two, TimingOp.Trigger(2, other))
            assertTrue(deck.effects(two).any { it.triggered })
            on(two, TimingOp.Trigger(deck.effects(two).indexOfFirst { it.triggered }, null))
            on(two, TimingOp.Remove(2))
            on(two, TimingOp.Add(shape, "entrance", "floatUp"))
            on(two, TimingOp.Add(shape, "exit", "floatDown"))
            assertEquals(4, deck.effects(two).size)
            on(two, TimingOp.Transition("fade", 700.0))
            assertEquals("fade", deck.transition(two).kind)
            assertTrue(deck.transitionFrame(two, 350.0).pieces.isNotEmpty())
            on(two, TimingOp.ApplyToAll)
            assertEquals("fade", deck.transition(one).kind)

            val into = ByteBuffer.allocateDirect(320 * 200 * 4)
            assertEquals(320, deck.still(two, 0, 320, 1, into).width)
            assertEquals(320, deck.morphPicture(one, two, 100.0, 320, 2, into).width)
            val drawn = deck.slide(two).layers.first { it.shape == shape }
            val red = """{"tints":[{"attribute":"fillcolor","from":null,"to":[255,0,0,255],"shift":[0,0,0],"progress":1.0}],"styles":{"style.fontWeight":"bold"}}"""
            assertTrue(deck.renderPiece(two, drawn, null, 1.0, drawn.bounds, 3, into, red).width > 0)

            val standing = deck.show(ShowOp.Start(two))
            val moving = deck.frame(two, 1, 400.0, emptyList()).layers.values.flatten()
            assertTrue(standing.clicks > 0)
            assertTrue(moving.isNotEmpty())
            assertTrue(deck.clips(two).isEmpty())
            deck.show(ShowOp.Stop)
        }
    }

    /** [deck]'s file again with a video on its first slide, written the way a presentation holds one. */
    private fun withClip(deck: File): File {
        val parts = LinkedHashMap<String, ByteArray>()
        ZipFile(deck).use { zip -> zip.entries().asSequence().forEach { parts[it.name] = zip.getInputStream(it).readBytes() } }
        fun change(name: String, before: String, added: String) {
            val text = parts.getValue(name).decodeToString()
            assertTrue(before in text)
            parts[name] = text.replaceFirst(before, added + before).toByteArray()
        }
        change(
            "ppt/slides/slide1.xml",
            "</p:spTree>",
            """<p:pic><p:nvPicPr><p:cNvPr id="90" name="clip"/><p:cNvPicPr/><p:nvPr><a:videoFile r:link="rId90"/><p:extLst>""" +
                """<p:ext uri="{DAA4B4D4-6D71-4841-9C94-3DE7FCFB9230}"><p14:media r:embed="rId91" """ +
                """xmlns:p14="http://schemas.microsoft.com/office/powerpoint/2010/main"/></p:ext></p:extLst></p:nvPr></p:nvPicPr>""" +
                """<p:blipFill><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x="0" y="0"/>""" +
                """<a:ext cx="914400" cy="914400"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:pic>""",
        )
        val relations = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        change(
            "ppt/slides/_rels/slide1.xml.rels",
            "</Relationships>",
            """<Relationship Id="rId90" Type="$relations/video" Target="../media/media1.mp4"/>""" +
                """<Relationship Id="rId91" Type="http://schemas.microsoft.com/office/2007/relationships/media" """ +
                """Target="../media/media1.mp4"/>""",
        )
        change("[Content_Types].xml", "</Types>", """<Default Extension="mp4" ContentType="video/mp4"/>""")
        parts["ppt/media/media1.mp4"] = byteArrayOf(0, 0, 0, 24)
        val made = File(temp.root, "clip.pptx")
        ZipOutputStream(made.outputStream()).use { zip ->
            for ((name, bytes) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
            }
        }
        return made
    }

    @Test
    fun captions_are_added_read_back_and_taken_off() {
        fresh().close()
        KernkraftDeck.open(withClip(File(temp.root, "new.pptx")).path, "dd/MM/yyyy").use { deck ->
            val slide = deck.opened.slides.first().id
            val clip = deck.clips(slide).single()
            assertTrue(clip.captions.isEmpty())
            val track = "WEBVTT\n\n00:00.000 --> 00:01.000\nHello\n"
            val file = temp.newFile("talk.vtt").apply { writeText(track) }
            deck.addCaption(slide, clip.shape, file.path, "English")
            assertEquals(listOf("English"), deck.clips(slide).single().captions)
            val into = ByteBuffer.allocateDirect(1024)
            val read = ByteArray(deck.caption(slide, clip.shape, 0, into))
            into.position(0)
            into.get(read)
            assertEquals(track, read.decodeToString())
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.RemoveCaptions(clip.shape))))
            assertTrue(deck.clips(slide).single().captions.isEmpty())
        }
    }
}

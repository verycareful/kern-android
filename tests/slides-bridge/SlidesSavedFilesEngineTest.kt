// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the editor's changes leave in the saved file: what was not changed stays as it was, and links, fields, line
 * breaks, direction, pictures and notes are carried. Skipped like [KernkraftDeckEngineTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SlidesSavedFilesEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val box = """<p:sp><p:nvSpPr><p:cNvPr id="91" name="Mixed"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr>""" +
        """<a:xfrm><a:off x="457200" y="4572000"/><a:ext cx="6096000" cy="914400"/></a:xfrm>""" +
        """<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr/><a:lstStyle/><a:p>""" +
        """<a:r><a:rPr lang="en-US"><a:hlinkClick r:id="rId9"/></a:rPr><a:t>link</a:t></a:r>""" +
        """<a:r><a:rPr lang="en-US"/><a:t> plain </a:t></a:r>""" +
        """<a:fld id="{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}" type="slidenum"><a:t>1</a:t></a:fld>""" +
        """<a:br/><a:r><a:rPr lang="en-US"/><a:t>next</a:t></a:r></a:p>""" +
        """<a:p><a:pPr rtl="1" algn="r"/><a:r><a:rPr lang="he-IL"/><a:t>שלום</a:t></a:r></a:p></p:txBody></p:sp>"""

    private val link = """<Relationship Id="rId9" Type="http://schemas.openxmlformats.org/officeDocument/2006/""" +
        """relationships/hyperlink" Target="https://example.org/" TargetMode="External"/>"""

    /** The sample deck, its first slide holding [box]. */
    private fun sample(): File {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = temp.newFile("deck.pptx")
        ZipFile("sample-files/kern-sample.pptx").use { zip ->
            ZipOutputStream(file.outputStream()).use { out ->
                for (entry in zip.entries()) {
                    var bytes = zip.getInputStream(entry).readBytes()
                    if (entry.name == "ppt/slides/slide1.xml") {
                        bytes = String(bytes).replace("</p:spTree>", "$box</p:spTree>").toByteArray()
                    }
                    if (entry.name == "ppt/slides/_rels/slide1.xml.rels") {
                        bytes = String(bytes).replace("</Relationships>", "$link</Relationships>").toByteArray()
                    }
                    out.putNextEntry(ZipEntry(entry.name))
                    out.write(bytes)
                }
            }
        }
        return file
    }

    private fun parts(file: File): Map<String, ByteArray> = ZipFile(file).use { zip ->
        zip.entries().asSequence().filterNot { it.isDirectory }.associate { it.name to zip.getInputStream(it).readBytes() }
    }

    private fun assertSameParts(expected: Map<String, ByteArray>, got: Map<String, ByteArray>) {
        assertEquals(expected.keys, got.keys)
        for ((name, bytes) in expected) assertArrayEquals(name, bytes, got[name])
    }

    private fun KernkraftDeck.saveTo(name: String): File {
        val file = File(temp.root, name)
        assertTrue(save(file.path, copy = true, replace = true, accepted = emptyList()).saved)
        return file
    }

    private val start = Position(0, 0)

    @Test
    fun saving_without_a_change_keeps_every_part_as_it_was() {
        val file = sample()
        KernkraftDeck.open(file.path).use { assertSameParts(parts(file), parts(it.saveTo("copy.pptx"))) }
    }

    @Test
    fun changes_all_undone_save_the_parts_as_they_were() {
        val file = sample()
        KernkraftDeck.open(file.path).use { deck ->
            val slide = deck.opened.slides.first().id
            deck.insertText(Target(slide, 91), start, start, "Typed ")
            deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.Move(listOf(91), 10f, 10f))))
            deck.edit(listOf(SlideEdit.Slides(SlideOp.Duplicate(listOf(slide)))))
            deck.edit(listOf(SlideEdit.Slides(SlideOp.SetNotes(slide, "New notes"))))
            repeat(4) { deck.undo() }
            assertSameParts(parts(file), parts(deck.saveTo("copy.pptx")))
        }
    }

    @Test
    fun typing_beside_a_link_field_and_break_keeps_them_and_each_direction() {
        KernkraftDeck.open(sample().path).use { deck ->
            val slide = deck.opened.slides.first().id
            val text = Target(slide, 91)
            val first = deck.paragraphs(text).first()
            // After " plain ", beside the field, and at the start of the right to left paragraph.
            val at = Position(0, "link plain ".length)
            deck.insertText(text, at, at, "typed ")
            deck.insertText(text, Position(1, 0), Position(1, 0), "א")
            val saved = String(parts(deck.saveTo("copy.pptx")).getValue("ppt/slides/slide1.xml"))
            assertTrue(deck.paragraphs(text).first().startsWith(first.take(at.offset) + "typed "))
            assertTrue(saved.contains("<a:hlinkClick r:id=\"rId9\""))
            assertTrue(saved.contains("type=\"slidenum\""))
            assertTrue(saved.contains("<a:br"))
            assertTrue(saved.contains("rtl=\"1\""))
            assertTrue(saved.contains("algn=\"r\""))
        }
    }

    @Test
    fun a_duplicate_carries_its_picture_link_and_notes() {
        KernkraftDeck.open(sample().path).use { deck ->
            val slide = deck.opened.slides.first().id
            deck.edit(listOf(SlideEdit.Slides(SlideOp.SetNotes(slide, "Say this"))))
            val picture = File(temp.root, "dot.png").apply {
                // A one pixel PNG.
                writeBytes(java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="))
            }
            deck.insertPicture(slide, picture.path, Box(10f, 10f, 40f, 40f))
            val slides = deck.edit(listOf(SlideEdit.Slides(SlideOp.Duplicate(listOf(slide))))).slides!!
            val copy = slides[1].id
            assertEquals("Say this", deck.slide(copy).notes)
            assertTrue(deck.slide(copy).layers.any { it.kind == "picture" })
            assertTrue(deck.paragraphs(Target(copy, 91)).first().startsWith("link"))
            val reopened = KernkraftDeck.open(deck.saveTo("copy.pptx").path)
            reopened.use { assertEquals(slides.size, it.opened.slides.size) }
        }
    }

    @Test
    fun a_deck_with_no_slides_takes_a_new_one() {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new.pptx")
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        KernkraftDeck.open(file.path).use { deck ->
            deck.edit(listOf(SlideEdit.Slides(SlideOp.Delete(deck.opened.slides.map { it.id }))))
            val empty = deck.saveTo("empty.pptx")
            KernkraftDeck.open(empty.path).use {
                assertTrue(it.opened.slides.isEmpty())
                assertEquals(1, it.edit(listOf(SlideEdit.Slides(SlideOp.Add(0, it.layouts().first().id)))).slides!!.size)
            }
        }
    }
}

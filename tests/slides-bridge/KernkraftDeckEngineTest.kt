// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The bridge against the engine itself. Skipped where the library is not on `java.library.path`: build it for this
 * machine with `cargo build -p kernkraft-jni --release` in kernkraft and add its folder to the path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KernkraftDeckEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun opened(change: (String) -> String = { it }): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = temp.newFile("deck.pptx")
        ZipFile("sample-files/kern-sample.pptx").use { zip ->
            ZipOutputStream(file.outputStream()).use { out ->
                for (entry in zip.entries()) {
                    val bytes = zip.getInputStream(entry).readBytes()
                    out.putNextEntry(ZipEntry(entry.name))
                    out.write(if (entry.name == "ppt/slides/slide1.xml") change(String(bytes)).toByteArray() else bytes)
                }
            }
        }
        return KernkraftDeck.open(file.path)
    }

    @Test
    fun a_shape_with_no_text_yet_says_so_and_takes_typing() {
        val shape = """<p:sp><p:nvSpPr><p:cNvPr id="90" name="Empty"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr>""" +
            """<a:xfrm><a:off x="457200" y="4572000"/><a:ext cx="2743200" cy="914400"/></a:xfrm>""" +
            """<a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr></p:sp>"""
        opened { it.replace("</p:spTree>", "$shape</p:spTree>") }.use { deck ->
            val first = deck.opened.slides.first().id
            val layer = deck.slide(first).layers.first { it.shape == 90 }
            assertEquals("shape", layer.kind)
            val x = layer.rect.x + layer.rect.width / 2
            val y = layer.rect.y + layer.rect.height / 2
            // What the editor goes by to put the caret into a shape that has no text yet.
            val refused = assertThrows(SlidesException::class.java) { deck.hitLayer(first, layer.id, x, y) }
            assertEquals("BadPosition", refused.kind)
            val target = Target(first, 90)
            assertEquals(listOf(""), deck.paragraphs(target))
            val start = Position(0, 0)
            assertEquals("NoText", assertThrows(SlidesException::class.java) { deck.caret(target, start, false) }.kind)
            deck.insertText(target, start, start, "Hi")
            assertEquals(listOf("Hi"), deck.paragraphs(target))
            assertTrue(deck.caret(target, Position(0, 2), false).bottomY > 0)
        }
    }

    @Test
    fun a_deck_opens_draws_takes_text_and_saves() {
        opened().use { deck ->
            val first = deck.opened.slides.first().id
            val slide = deck.slide(first)
            val layers = listOfNotNull(slide.background) + slide.layers
            val buffers = layers.map { layer ->
                val width = ceil(layer.bounds.width.toDouble()).toInt() + 1
                val height = ceil(layer.bounds.height.toDouble()).toInt() + 1
                val buffer = ByteBuffer.allocateDirect(4 * width * height)
                deck.render(first, layer.id, layer.revision, 1.0, null, 1, buffer)
            }
            assertTrue(buffers.any { it.width > 0 })
            val typed = slide.layers.firstNotNullOf { layer ->
                if (layer.kind != "shape" || layer.origin != LayerOrigin.SLIDE) return@firstNotNullOf null
                val x = layer.rect.x + layer.rect.width / 2
                val y = layer.rect.y + layer.rect.height / 2
                runCatching { deck.hitLayer(first, layer.id, x, y) }.getOrNull()
            }
            val before = deck.paragraphs(typed.target)
            val composed = deck.compose(typed.target, typed.at, typed.at, "Kern😀")
            deck.commit()
            assertEquals(typed.target, composed.changes.caretTarget)
            assertNotEquals(before, deck.paragraphs(typed.target))
            val caret = deck.caret(typed.target, composed.to, false)
            assertTrue(caret.bottomY > caret.topY)
            assertEquals(typed.target, deck.hit(typed.target, caret.topX, (caret.topY + caret.bottomY) / 2).target)
            assertTrue(deck.selection(typed.target, composed.from, composed.to).isNotEmpty())
            deck.move(typed.target, composed.to, false, Movement.LineUp(caret.column))
            deck.move(typed.target, composed.to, false, Movement.WordBack)
            deck.setRunStyle(typed.target, composed.from, composed.to, RunChange(bold = true, size = 30f, colour = "E53935"))
            assertEquals(Toggle.ON, deck.style(typed.target, composed.from, composed.to).bold)
            val yellow = TextHighlight.Of("FFFF00")
            deck.setRunStyle(typed.target, composed.from, composed.to, RunChange(highlight = yellow, caps = TextCaps.ALL, spacing = 3.0))
            val set = ParagraphChange(rtl = true, line = Spacing.Percent(150.0), before = Spacing.Points(6.0), after = Spacing.Points(12.0))
            deck.edit(listOf(SlideEdit.Paragraph(typed.target, composed.from, composed.to, set)))
            val read = deck.style(typed.target, composed.from, composed.to)
            assertEquals(yellow, read.highlight)
            assertEquals(TextCaps.ALL, read.caps)
            assertEquals(3.0, read.spacing!!, 0.01)
            assertEquals(Toggle.ON, read.rtl)
            assertEquals(set.line, read.line)
            assertEquals(set.before, read.before)
            assertEquals(set.after, read.after)
            repeat(2) { deck.undo() }
            deck.setAlignment(typed.target, composed.from, composed.to, Align.CENTER)
            deck.insertText(typed.target, composed.from, composed.from, "\n")
            deck.deleteText(typed.target, composed.from, Position(composed.from.paragraph + 1, 0))
            val saved = deck.save(null, copy = false, replace = false, accepted = emptyList())
            assertTrue(saved.saved)
            repeat(5) { deck.undo() }
            assertEquals(before, deck.paragraphs(typed.target))
            assertTrue(deck.redo().canUndo)
            assertTrue(deck.thumbnail(first, 160, 2, ByteBuffer.allocateDirect(4 * 161 * 200)).width > 0)
        }
    }

    @Test
    fun a_slide_is_spell_checked_by_the_engine() {
        val deck = opened { it.replaceFirst(Regex("<a:t>[^<]*</a:t>"), "<a:t>A helo word</a:t>") }
        try {
            val first = deck.opened.slides.first().id
            val marks = deck.spelling(first, "en-GB")
            val mark = marks.single { it.word == "helo" }
            assertEquals(2 to 6, mark.from.offset to mark.to.offset)
            assertTrue(deck.selection(mark.target, mark.from, mark.to).isNotEmpty())
        } finally {
            deck.close()
        }
    }
}

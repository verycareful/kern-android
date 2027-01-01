// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.slidesbridge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exports made by the engine itself from the requests the bridge builds. Skipped like [KernkraftDeckEngineTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlidesExportEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun fresh(): KernkraftDeck {
        assumeTrue("libkernkraft_jni is not on java.library.path", KernkraftSlides.available)
        KernkraftDeck.init(temp.newFolder("painter").path, 64L shl 20, 32L shl 20)
        val file = File(temp.root, "new.pptx")
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        return KernkraftDeck.open(file.path, "dd/MM/yyyy")
    }

    private fun File.starts(vararg bytes: Int) = readBytes().take(bytes.size) == bytes.map { it.toByte() }

    @Test
    fun a_deck_is_written_as_a_pdf_in_every_layout_and_a_slide_as_pictures() {
        fresh().use { deck ->
            val slide = deck.opened.slides.first().id
            for (layout in PrintLayout.values()) {
                val pdf = File(temp.root, "${layout.wire}.pdf")
                val options = PdfOptions(layout, perPage = 9, slides = listOf(slide), frames = true, grey = true, paper = Paper.LETTER)
                deck.exportPdf(pdf.path, options, 1L)
                assertTrue(layout.wire, pdf.starts(0x25, 0x50, 0x44, 0x46))
            }
            val png = File(temp.root, "slide.png")
            deck.exportPicture(slide, png.path, 640, 2L)
            assertTrue(png.starts(0x89, 0x50, 0x4E, 0x47))
            val jpeg = File(temp.root, "slide.jpg")
            deck.exportPicture(slide, jpeg.path, 640, 3L)
            assertTrue(jpeg.starts(0xFF, 0xD8, 0xFF))
        }
    }

    @Test
    fun an_export_of_only_hidden_slides_says_there_is_nothing() {
        fresh().use { deck ->
            val slide = deck.opened.slides.first().id
            deck.edit(listOf(SlideEdit.Slides(SlideOp.Hide(listOf(slide), true))))
            try {
                deck.exportPdf(File(temp.root, "none.pdf").path, PdfOptions(), 1L)
                fail("exported nothing without saying so")
            } catch (e: SlidesException) {
                assertEquals(EngineNames.NOTHING_TO_EXPORT, e.kind)
            }
        }
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.slidesbridge.Box
import dev.kern.slidesbridge.KernkraftDeck
import dev.kern.slidesbridge.KernkraftSlides
import dev.kern.slidesbridge.ObjectOp
import dev.kern.slidesbridge.Position
import dev.kern.slidesbridge.SlideEdit
import dev.kern.slidesbridge.SlideOp
import dev.kern.slidesbridge.Target
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** New decks, new slides of each layout, text boxes and duplicates, saved by the engine on Android's own runtime. */
@RunWith(AndroidJUnit4::class)
class SlidesSaveInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun a_new_deck_takes_slides_and_text_and_saves() {
        assumeTrue("the slides engine is not in this build", KernkraftSlides.available)
        startEngine(context)
        val file = File(context.cacheDir, "instrumented.pptx").apply { delete() }
        KernkraftDeck.newDeck(KernkraftDeck.themes().first().name, 960f, 540f, file.path)
        KernkraftDeck.open(file.path).use { deck ->
            deck.layouts().forEach { deck.edit(listOf(SlideEdit.Slides(SlideOp.Add(1, it.id)))) }
            val slide = deck.opened.slides.first().id
            val box = deck.edit(listOf(SlideEdit.Objects(slide, ObjectOp.InsertTextBox(Box(100f, 100f, 300f, 60f))))).shapes.single()
            val start = Position(0, 0)
            deck.insertText(Target(slide, box), start, start, "Saved on the device")
            val ids = deck.edit(listOf(SlideEdit.Slides(SlideOp.Add(1, deck.layouts().first().id)))).slides!!.map { it.id }
            val slides = deck.edit(listOf(SlideEdit.Slides(SlideOp.Duplicate(ids)))).slides!!.size
            assertTrue(deck.save(null, copy = false, replace = false, accepted = emptyList()).saved)
            KernkraftDeck.open(file.path).use {
                assertEquals(slides, it.opened.slides.size)
                assertEquals(listOf("Saved on the device"), it.paragraphs(Target(slide, box)))
            }
        }
    }
}

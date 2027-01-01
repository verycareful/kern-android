// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import dev.kern.R
import dev.kern.browser.NewFileChoice
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.slidesbridge.DeckTheme
import dev.kern.slidesbridge.KernkraftDeck
import dev.kern.slidesbridge.KernkraftSlides
import java.io.File
import java.io.IOException
import java.util.UUID

/** The look and size a new presentation is made with. */
data class DeckChoice(val theme: String, val width: Float, val height: Float) : NewFileChoice

/** New presentations, made by the engine from one of Kern's own themes. */
interface DeckMaker {
    /** The themes on offer, none where no presentation can be made. */
    fun themes(): List<DeckTheme>

    /** The bytes of a new deck of one title slide. */
    fun make(choice: DeckChoice): ByteArray
}

class KernkraftDeckMaker(private val context: Context) : DeckMaker {

    override fun themes(): List<DeckTheme> {
        if (!KernkraftSlides.available) return emptyList()
        return try {
            startEngine(context)
            KernkraftDeck.themes()
        } catch (e: IOException) {
            emptyList()
        }
    }

    override fun make(choice: DeckChoice): ByteArray {
        if (!KernkraftSlides.available) throw UiTextIOException(uiText(R.string.slides_engine_missing))
        startEngine(context)
        val file = File(context.cacheDir, "new-deck-${UUID.randomUUID()}.pptx")
        return try {
            KernkraftDeck.newDeck(choice.theme, choice.width, choice.height, file.path)
            file.readBytes()
        } finally {
            file.delete()
        }
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.app.ActivityManager
import android.content.Context
import android.text.format.DateFormat
import dev.kern.R
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.shared.io.SystemFontFiles
import dev.kern.shared.io.Words
import dev.kern.slidesbridge.KernkraftDeck
import dev.kern.slidesbridge.KernkraftSlides
import dev.kern.slidesbridge.SlidesDeck
import java.io.File
import java.text.SimpleDateFormat

private const val MIB = 1024L * 1024L

/** How much the engine and the app may keep for a deck's pictures, by the class of the device. */
data class SlideMemory(val deck: Long, val painter: Long, val pictures: Long) {
    companion object {
        /**
         * The device's memory class is the heap one app may have; the engine's pictures are sized to it, and halved on
         * a device that says it is short of memory.
         */
        fun of(memoryClassMb: Int, lowRam: Boolean): SlideMemory {
            val whole = memoryClassMb * MIB / if (lowRam) 2 else 1
            return SlideMemory(deck = whole, painter = whole / 2, pictures = whole / 2)
        }

        fun of(context: Context): SlideMemory {
            val manager = context.getSystemService(ActivityManager::class.java)
            return of(manager.memoryClass, manager.isLowRamDevice)
        }
    }
}

/** Opens the deck in a plain file. */
fun interface DeckOpener {
    /** Opens the deck in [file], with [password] where it is protected. */
    fun open(file: File, password: String?): SlidesDeck
}

/** Opens decks with the engine in `libkernkraft_jni.so`, which is made once for the process. */
class KernkraftDeckOpener(private val context: Context) : DeckOpener {

    override fun open(file: File, password: String?): SlidesDeck {
        if (!KernkraftSlides.available) throw UiTextIOException(uiText(R.string.slides_engine_missing))
        startEngine(context)
        // Chart dates that follow the system are shown in its own order.
        val dates = (DateFormat.getDateFormat(context) as? SimpleDateFormat)?.toPattern()
        return KernkraftDeck.open(file.path, dates, password)
    }
}

private object EngineStart {
    var started = false
    var fonts = false
}

/** Makes the slides engine, once for the process, and hands it the system's fonts. */
internal fun startEngine(context: Context) = synchronized(EngineStart) {
    if (!EngineStart.started) {
        val memory = SlideMemory.of(context)
        val state = File(context.cacheDir, "kernkraft/slides-painter")
        KernkraftDeck.init(state.path, memory.deck, memory.painter)
        EngineStart.started = true
    }
    // A failure here is tried again at the next opening.
    if (!EngineStart.fonts) {
        KernkraftDeck.setSystemFonts(SystemFontFiles.filesIn(SystemFontFiles.FOLDERS))
        EngineStart.fonts = true
    }
}

internal const val PPTX_EXTENSION = "pptx"
internal const val PPTM_EXTENSION = "pptm"

/** The kinds of deck the engine writes. */
private val DECK_EXTENSIONS = setOf(PPTX_EXTENSION, PPTM_EXTENSION, "ppsx", "ppsm", "potx", "potm")

/** The old binary kinds, which the engine reads and never writes. */
private val OLD_DECK_EXTENSIONS = setOf("ppt", "pps", "pot")

/** The name of the working copy of the deck called [name], which keeps its kind. */
internal fun deckFileName(name: String): String {
    val extension = name.substringAfterLast('.', "").lowercase()
    val kept = extension.takeIf { it in DECK_EXTENSIONS || it in OLD_DECK_EXTENSIONS }
    return "deck." + (kept ?: PPTX_EXTENSION)
}

/** The extension of a deck the engine writes for a working copy of kind [extension]. */
internal fun deckExtension(extension: String): String = extension.takeIf { it in DECK_EXTENSIONS } ?: PPTX_EXTENSION

/** What the slide editor says of its working copy. */
internal val DECK_WORDS =
    Words(R.string.slides_changed_outside, R.string.slides_write_differs, R.string.slides_folder_failed)

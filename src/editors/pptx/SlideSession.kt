// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.app.ActivityManager
import android.content.Context
import dev.kern.R
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.shared.io.DocumentTarget
import dev.kern.shared.io.FileStamp
import dev.kern.shared.io.SystemFontFiles
import dev.kern.slidesbridge.KernkraftDeck
import dev.kern.slidesbridge.KernkraftSlides
import dev.kern.slidesbridge.SlidesDeck
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.UUID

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
    fun open(file: File): SlidesDeck
}

/** Opens decks with the engine in `libkernkraft_jni.so`, which is made once for the process. */
class KernkraftDeckOpener(private val context: Context) : DeckOpener {

    override fun open(file: File): SlidesDeck {
        if (!KernkraftSlides.available) throw UiTextIOException(uiText(R.string.slides_engine_missing))
        start(context)
        return KernkraftDeck.open(file.path)
    }

    private companion object {
        private var started = false
        private var fonts = false

        @Synchronized
        fun start(context: Context) {
            if (!started) {
                val memory = SlideMemory.of(context)
                val state = File(context.cacheDir, "kernkraft/slides-painter")
                KernkraftDeck.init(state.path, memory.deck, memory.painter)
                started = true
            }
            // A failure here is tried again at the next opening.
            if (!fonts) {
                KernkraftDeck.setSystemFonts(SystemFontFiles.filesIn(SystemFontFiles.FOLDERS))
                fonts = true
            }
        }
    }
}

/** A deck's extensions; anything else is saved as a presentation. */
private val DECK_EXTENSIONS = setOf("pptx", "pptm", "ppsx", "ppsm", "potx", "potm")

/**
 * The engine's working copy of one open deck. The engine reads and writes plain files, so the document is copied into a
 * folder of its own, and a save is written back from there once it is whole, only over the document as it was read.
 */
class SlideSession private constructor(
    private val folder: File,
    /** The copy the engine opens and saves. */
    val file: File,
    private val target: DocumentTarget,
    private var stamp: FileStamp,
) {
    private val marker = File(folder, UNWRITTEN)

    /** A save that did not reach the document is held in the copy, which is then kept. */
    val unwritten: Boolean get() = marker.exists()

    /**
     * Writes the engine's saved copy over the document. Refused when the document is not what was last read or written,
     * so another app's change is never lost.
     */
    fun writeBack() {
        marker.createNewFile()
        if (FileStamp.of(target.openRead()) != stamp) {
            throw UiTextIOException(uiText(R.string.slides_changed_outside))
        }
        val saved = FileStamp.of(file.inputStream())
        try {
            write(file, target)
        } catch (e: IOException) {
            // What is there now is this failed write, not another app's change, so a later save may replace it.
            try {
                stamp = FileStamp.of(target.openRead())
            } catch (unread: IOException) {
                e.addSuppressed(unread)
            }
            throw e
        }
        stamp = saved
        marker.delete()
    }

    /** Where a copy of the deck is written before it goes to [writeCopy]. */
    fun copyFile(): File = File(folder, "copy.${file.extension}")

    /** Writes [copy] to [to], and removes [copy]. */
    fun writeCopy(copy: File, to: DocumentTarget) {
        try {
            write(copy, to)
        } finally {
            copy.delete()
        }
    }

    private fun write(from: File, to: DocumentTarget) {
        to.openTruncate().use { out -> from.inputStream().use { it.copyTo(out) } }
        if (FileStamp.of(to.openRead()) != FileStamp.of(from.inputStream())) {
            throw UiTextIOException(uiText(R.string.slides_write_differs))
        }
    }

    /** Removes the working copy, unless it holds a save that never reached the document. */
    fun close() {
        if (!unwritten) folder.deleteRecursively()
        openFolders.remove(folder.name)
    }

    companion object {
        private val openFolders: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

        /** A file in a folder that holds a save not yet written to its document, so the folder is not cleared away. */
        private const val UNWRITTEN = "unwritten"

        /** Copies [target], named [name], into a new folder under [root], clearing away folders left behind. */
        fun open(root: File, target: DocumentTarget, name: String): SlideSession {
            clear(root)
            val folder = File(root, UUID.randomUUID().toString())
            if (!folder.mkdirs()) throw UiTextIOException(uiText(R.string.slides_folder_failed))
            openFolders.add(folder.name)
            try {
                val extension = name.substringAfterLast('.', "").lowercase()
                val file = File(folder, "deck.${extension.takeIf { it in DECK_EXTENSIONS } ?: "pptx"}")
                target.openRead().use { input -> file.outputStream().use { input.copyTo(it) } }
                return SlideSession(folder, file, target, FileStamp.of(file.inputStream()))
            } catch (e: Throwable) {
                folder.deleteRecursively()
                openFolders.remove(folder.name)
                throw e
            }
        }

        private fun clear(root: File) {
            root.listFiles().orEmpty()
                .filter { it.name !in openFolders && !File(it, UNWRITTEN).exists() }
                .forEach { it.deleteRecursively() }
        }
    }
}

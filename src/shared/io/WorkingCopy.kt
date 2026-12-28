// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.io

import androidx.annotation.StringRes
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.UUID

/** What an editor says when its working copy cannot do its part. */
data class Words(@StringRes val changedOutside: Int, @StringRes val writeDiffers: Int, @StringRes val folderFailed: Int)

/**
 * An engine's working copy of one open document. An engine reads and writes plain files, so the document is copied into
 * a folder of its own, and a save is written back from there once it is whole, only over the document as it was read.
 */
class WorkingCopy private constructor(
    val folder: File,
    file: File,
    target: DocumentTarget,
    stamp: FileStamp,
    private val words: Words,
) {
    /** The copy the engine opens and saves. */
    var file = file
        private set

    private var target = target

    /** The stamp of the document as it was last read or written. */
    var stamp = stamp
        private set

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
            throw UiTextIOException(uiText(words.changedOutside))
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

    /** Where a copy of the deck of kind [extension] is written before it goes to [writeCopy]. */
    fun copyFile(extension: String = file.extension): File = File(folder, "copy.$extension")

    /** Makes [to], which now holds what [engineFile] does, the document, and [engineFile] the engine's copy of it. */
    fun adopt(engineFile: File, to: DocumentTarget) {
        stamp = FileStamp.of(to.openRead())
        target = to
        file = engineFile
    }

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
            throw UiTextIOException(uiText(words.writeDiffers))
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

        /**
         * Copies [target] into a new folder under [root], to a file named [fileName], clearing away folders left
         * behind.
         */
        fun open(root: File, target: DocumentTarget, fileName: String, words: Words): WorkingCopy =
            make(root, target, fileName, target.openRead(), null, words)

        /**
         * Takes up changes kept in [kept], made to a document that was stamped [stamp]: they are written to [target] only
         * if it still is that.
         */
        fun restore(
            root: File,
            target: DocumentTarget,
            kept: File,
            fileName: String,
            stamp: FileStamp,
            words: Words,
        ): WorkingCopy = make(root, target, fileName, kept.inputStream(), stamp, words)

        private fun make(
            root: File,
            target: DocumentTarget,
            fileName: String,
            from: InputStream,
            stamp: FileStamp?,
            words: Words,
        ): WorkingCopy = from.use { input ->
            clear(root)
            val folder = File(root, UUID.randomUUID().toString())
            if (!folder.mkdirs()) throw UiTextIOException(uiText(words.folderFailed))
            openFolders.add(folder.name)
            try {
                val file = File(folder, fileName)
                file.outputStream().use { input.copyTo(it) }
                WorkingCopy(folder, file, target, stamp ?: FileStamp.of(file.inputStream()), words)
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

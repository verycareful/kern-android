// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.editors.pptx

import android.content.Context
import android.net.Uri
import dev.kern.R
import dev.kern.i18n.UiTextIOException
import dev.kern.i18n.uiText
import dev.kern.shared.io.FileStamp
import dev.kern.shared.io.toHex
import dev.kern.slidesbridge.Problem
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val DETAILS = "recovery.json"
private const val STAGED_DETAILS = "recovery.json.writing"

/**
 * Changes not yet saved: the deck as the engine holds it, the stamp of the document it was read from, and what saving it
 * has to ask about. A [converted] deck was read from an old presentation, which is never written, and [notCarried] is what
 * the old one held that the deck does not.
 */
data class RecoveredDeck(
    val file: File,
    val stamp: FileStamp,
    val asks: List<String>,
    val converted: Boolean = false,
    val notCarried: List<Problem> = emptyList(),
)

/**
 * Keeps unsaved changes to presentations where they outlive the app being stopped: one folder for each document, in
 * storage that is not backed up.
 */
class SlideRecovery(private val root: File) {

    constructor(context: Context) : this(File(context.noBackupFilesDir, "slides-recovery"))

    private fun folder(uri: Uri): File =
        File(root, MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).toHex())

    /** The changes kept for the document at [uri], or null where there are none that can be read. */
    fun find(uri: Uri): RecoveredDeck? {
        val folder = folder(uri)
        return try {
            val details = JSONObject(File(folder, DETAILS).readText())
            val file = File(folder, details.getString("file"))
            if (!file.isFile) return null
            val asks = details.getJSONArray("asks")
            val lost = details.optJSONArray("notCarried") ?: JSONArray()
            RecoveredDeck(
                file,
                FileStamp(details.getLong("length"), details.getString("sha256")),
                List(asks.length()) { asks.getString(it) },
                details.optBoolean("converted"),
                List(lost.length()) {
                    val item = lost.getJSONObject(it)
                    Problem(if (item.isNull("slide")) null else item.getInt("slide"), item.getString("what"))
                },
            )
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        }
    }

    /**
     * Keeps the changes to [uri], read from a document stamped [stamp], written by [save] into the file given to it,
     * which answers what saving had to ask about. The last copy stays until the new one is whole.
     */
    fun keep(
        uri: Uri,
        stamp: FileStamp,
        extension: String,
        converted: Boolean,
        notCarried: List<Problem>,
        save: (File) -> List<String>,
    ) {
        val folder = folder(uri)
        if (!folder.isDirectory && !folder.mkdirs()) throw UiTextIOException(uiText(R.string.slides_recovery_failed))
        val written = File(folder, "writing.$extension")
        val asks = save(written)
        val deck = File(folder, "deck.$extension")
        replace(written, deck)
        val details = JSONObject()
            .put("file", deck.name)
            .put("length", stamp.length)
            .put("sha256", stamp.sha256)
            .put("asks", JSONArray(asks))
            .put("converted", converted)
            .put("notCarried", JSONArray(notCarried.map { JSONObject().put("slide", it.slide ?: JSONObject.NULL).put("what", it.what) }))
        val staged = File(folder, STAGED_DETAILS)
        FileOutputStream(staged).use {
            it.write(details.toString().toByteArray())
            it.fd.sync()
        }
        replace(staged, File(folder, DETAILS))
    }

    private fun replace(from: File, to: File) {
        if (!from.renameTo(to)) throw UiTextIOException(uiText(R.string.slides_recovery_failed))
    }

    fun drop(uri: Uri) {
        folder(uri).deleteRecursively()
    }
}

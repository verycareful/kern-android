// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.place

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import dev.kern.shared.io.DocumentIo
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * Where the reader was in each file, for the [limit] files used last: a few named numbers
 * per file, which only the file's editor understands (see [PlaceKeeper]).
 *
 * The places live in one small [file], read once and written whole after each change. All of
 * it happens on one background thread, in order, so a [get] sees every [put] made before it.
 * A place is a convenience: when the file cannot be read or written that is logged, and the
 * documents open at their start.
 */
class PlaceStore internal constructor(private val file: File, private val limit: Int = MAX_FILES) {

    private val thread = Executors.newSingleThreadExecutor { work ->
        Thread(work, TAG).apply { isDaemon = true }
    }

    /** The places by file, the one used longest ago first. Touched only on [thread]. */
    private val places: LinkedHashMap<String, Map<String, Int>> by lazy(LazyThreadSafetyMode.NONE) { read() }

    /** The place kept for [uri], or an empty one. Waits for the store's thread, so not for the main one. */
    fun get(uri: Uri): Map<String, Int> = thread.submit(Callable { places[keyOf(uri)].orEmpty() }).get()

    /** Keeps [place] for [uri], as the file used last. */
    fun put(uri: Uri, place: Map<String, Int>) {
        thread.execute {
            val key = keyOf(uri)
            places.remove(key)
            places[key] = place
            while (places.size > limit) places.remove(places.keys.first())
            write()
        }
    }

    /** Drops the place kept for [uri]. */
    fun forget(uri: Uri) {
        thread.execute { if (places.remove(keyOf(uri)) != null) write() }
    }

    private fun read(): LinkedHashMap<String, Map<String, Int>> {
        val read = LinkedHashMap<String, Map<String, Int>>()
        if (!file.exists()) return read
        try {
            val entries = JSONArray(AtomicFile(file).readFully().toString(Charsets.UTF_8))
            for (i in 0 until entries.length()) {
                val entry = entries.getJSONObject(i)
                val place = entry.getJSONObject(PLACE)
                read[entry.getString(FILE)] = place.keys().asSequence().associateWith(place::getInt)
            }
        } catch (e: Exception) {
            Log.w(TAG, "The kept places cannot be read", e)
        }
        return read
    }

    private fun write() {
        val entries = JSONArray()
        for ((key, place) in places) entries.put(JSONObject().put(FILE, key).put(PLACE, JSONObject(place)))
        val target = AtomicFile(file)
        try {
            val out = target.startWrite()
            try {
                out.write(entries.toString().toByteArray(Charsets.UTF_8))
                target.finishWrite(out)
            } catch (e: Exception) {
                target.failWrite(out)
                throw e
            }
        } catch (e: Exception) {
            Log.w(TAG, "The places cannot be kept", e)
        }
    }

    companion object {
        internal const val MAX_FILES = 200
        private const val FILE_NAME = "places.json"
        private const val FILE = "file"
        private const val PLACE = "place"
        private const val TAG = "kern-places"

        private val stores = ConcurrentHashMap<File, PlaceStore>()

        /** The app's store. It names files the user opened, so it stays out of Android's backup. */
        fun of(context: Context): PlaceStore =
            stores.getOrPut(File(context.applicationContext.noBackupFilesDir, FILE_NAME)) { file -> PlaceStore(file) }

        private inline fun ConcurrentHashMap<File, PlaceStore>.getOrPut(file: File, make: (File) -> PlaceStore): PlaceStore =
            this[file] ?: make(file).let { made -> putIfAbsent(file, made) ?: made }

        /**
         * What a file goes by: its path when [uri] names a file on the device's storage, so the
         * same file has one place whether it was opened from Kern's list or the system's picker,
         * else the address the other app gave.
         */
        internal fun keyOf(uri: Uri): String {
            val file = DocumentIo.localFile(uri) ?: return uri.toString()
            return runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        }
    }
}

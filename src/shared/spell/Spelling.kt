// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kern.spellbridge.KernkraftSpell
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Spelling for every editor: the switch, the language, the words the user added and the dictionaries they picked, kept
 * in Kern's own settings. Checking is kernkraft's; the phone's checker is not used.
 *
 * @param folder where picked dictionaries are copied.
 */
class Spelling(
    private val engine: SpellEngine,
    private val prefs: SharedPreferences,
    private val folder: File,
    private val available: () -> Boolean,
) {
    var enabled by mutableStateOf(prefs.getBoolean(KEY_ENABLED, true))
        private set

    /** The language a file that names none is checked in. */
    var language by mutableStateOf(prefs.getString(KEY_LANGUAGE, null) ?: usualLanguage(Locale.getDefault()))
        private set

    /** Goes up with every change that can alter what is underlined. */
    var revision by mutableIntStateOf(0)
        private set

    private var started = false

    fun updateEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        revision++
    }

    fun updateLanguage(tag: String) {
        language = tag
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
        revision++
    }

    /** Whether words are checked here: the switch is on and the build has the checker. */
    val working: Boolean get() = enabled && available()

    private fun words(): Set<String> = prefs.getStringSet(KEY_WORDS, null).orEmpty()

    /** Hands the engine what is kept here, once. */
    @Synchronized
    private fun start() {
        if (started) return
        engine.setDictionaries(dictionaries())
        engine.setWords(words())
        started = true
    }

    /**
     * Readies the engine for a check it makes itself, such as a slide's: false when nothing is to be checked.
     */
    fun prepare(): Boolean = working && try {
        start()
        true
    } catch (e: IOException) {
        Log.w(TAG, "not checked: ${e.message}")
        false
    }

    private fun dictionaries(): List<File> = folder.listFiles { file -> file.extension == DIC }?.sorted().orEmpty()

    /**
     * The words of [text] that no dictionary has, none while spelling is off. A language with no dictionary underlines
     * nothing.
     */
    fun check(text: String, language: String = this.language, markdown: Boolean = false): List<Misspelt> {
        if (!working) return emptyList()
        return try {
            start()
            engine.check(text, language, markdown)
        } catch (e: IOException) {
            // Nothing is underlined rather than the editor failing; the log names why.
            Log.w(TAG, "not checked: ${e.message}")
            emptyList()
        }
    }

    fun suggest(word: String, language: String = this.language): List<String> = try {
        start()
        engine.suggest(word, language)
    } catch (e: IOException) {
        Log.w(TAG, "no suggestions: ${e.message}")
        emptyList()
    }

    /** Adds [word] to the user's own list. */
    fun add(word: String) {
        val words = words() + word
        prefs.edit().putStringSet(KEY_WORDS, words).apply()
        try {
            start()
            engine.setWords(words)
        } catch (e: IOException) {
            Log.w(TAG, "word not added: ${e.message}")
        }
        revision++
    }

    /** The languages there is a dictionary for. */
    fun languages(): List<String> = try {
        start()
        engine.languages().distinct().sorted()
    } catch (e: IOException) {
        Log.w(TAG, "no languages: ${e.message}")
        emptyList()
    }

    /**
     * Copies a picked dictionary, its `.dic` and `.aff` files by name, into Kern's own storage. Both are needed and
     * must share a name; false when they do not.
     */
    fun addDictionary(files: List<Pair<String, ByteArray>>): Boolean {
        val named = files.associate { (name, bytes) -> name.substringAfterLast('/') to bytes }
        val dic = named.keys.singleOrNull { it.endsWith(".$DIC", ignoreCase = true) } ?: return false
        val stem = dic.dropLast(DIC.length + 1)
        val aff = named.keys.singleOrNull { it.equals("$stem.$AFF", ignoreCase = true) } ?: return false
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException(folder.path)
        File(folder, "$stem.$DIC").writeBytes(named.getValue(dic))
        File(folder, "$stem.$AFF").writeBytes(named.getValue(aff))
        start()
        engine.setDictionaries(dictionaries())
        revision++
        return true
    }

    companion object {
        private const val TAG = "Spelling"
        private const val DIC = "dic"
        private const val AFF = "aff"
        private const val PREFS = "kern_spelling"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_WORDS = "words"

        /** English as the phone writes it where Kern has it built in, and American otherwise. */
        internal fun usualLanguage(locale: Locale): String = when {
            locale.language != "en" -> "en-US"
            locale.country in AMERICAN -> "en-US"
            else -> "en-GB"
        }

        private val AMERICAN = setOf("", "US", "CA", "PH")

        @Volatile
        private var shared: Spelling? = null

        /** The one instance of the process. */
        fun of(context: Context): Spelling = shared ?: synchronized(this) {
            shared ?: Spelling(
                KernkraftSpellEngine(),
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                File(context.applicationContext.filesDir, "dictionaries"),
                { KernkraftSpell.available },
            ).also { shared = it }
        }
    }
}

// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

package dev.kern.shared.spell

import dev.kern.spellbridge.KernkraftSpell
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A word no dictionary has, at [from] to [to] in the text checked, in UTF-16 code units. */
data class Misspelt(val from: Int, val to: Int, val word: String) {
    /** Whether [text] still holds the word here: marks trail the typing by a moment. */
    fun standsIn(text: CharSequence): Boolean = to <= text.length && text.substring(from, to) == word
}

/** The checker's refusal: [kind] is its name for the error. */
class SpellException(val kind: String, message: String) : IOException(message)

/** What checks words. */
interface SpellEngine {
    fun check(text: String, language: String, markdown: Boolean): List<Misspelt>

    fun suggest(word: String, language: String): List<String>

    /** The words that are right besides the dictionaries'. Replaces the list. */
    fun setWords(words: Collection<String>)

    /** The dictionaries picked besides the built in ones. */
    fun setDictionaries(files: List<File>)

    /** The languages there is a dictionary for, as BCP 47 tags. */
    fun languages(): List<String>
}

/** kernkraft's checker. */
class KernkraftSpellEngine : SpellEngine {

    override fun check(text: String, language: String, markdown: Boolean): List<Misspelt> {
        val request = JSONObject().put("text", text).put("language", language).put("markdown", markdown)
        val words = call(KernkraftSpell::nativeCheck, request).getJSONArray("words")
        return List(words.length()) {
            val word = words.getJSONObject(it)
            Misspelt(word.getInt("from"), word.getInt("to"), word.getString("word"))
        }
    }

    override fun suggest(word: String, language: String): List<String> {
        val request = JSONObject().put("word", word).put("language", language).put("most", MOST_SUGGESTIONS)
        return call(KernkraftSpell::nativeSuggest, request).getJSONArray("suggestions").strings()
    }

    override fun setWords(words: Collection<String>) {
        call(KernkraftSpell::nativeSetWords, JSONObject().put("words", JSONArray(words)))
    }

    override fun setDictionaries(files: List<File>) {
        call(KernkraftSpell::nativeSetDictionaries, JSONObject().put("files", JSONArray(files.map { it.path })))
    }

    override fun languages(): List<String> {
        val languages = call(KernkraftSpell::nativeLanguages, JSONObject()).getJSONArray("languages")
        return List(languages.length()) { languages.getJSONObject(it).getString("tag") }
    }

    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }

    private fun call(native: (String) -> String, request: JSONObject): JSONObject {
        val text = native(request.toString())
        val answer = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw SpellException(UNREADABLE, e.message.orEmpty())
        }
        if (!answer.optBoolean("ok", false)) {
            val kind = answer.optString("kind")
            throw SpellException(kind, answer.optString("message").ifEmpty { kind })
        }
        return answer
    }

    private companion object {
        const val MOST_SUGGESTIONS = 6
        const val UNREADABLE = "Unreadable"
    }
}

package dev.kern.i18n

import android.icu.lang.UCharacter
import java.text.Normalizer
import java.util.Locale

/**
 * Capitals for interface labels, by the rules of the language the label is shown in: Turkish keeps
 * the dot on its capital i, Greek drops most accents.
 *
 * Georgian letters stay as they are. Ordinary Georgian writing has one case, and the heading
 * capitals Unicode maps them to are missing from older fonts.
 */
object Capitals {
    fun of(text: String, locale: Locale): String {
        val result = StringBuilder(text.length)
        var start = 0
        while (start < text.length) {
            val georgian = isGeorgian(text.codePointAt(start))
            var end = start
            while (end < text.length && isGeorgian(text.codePointAt(end)) == georgian) {
                end += Character.charCount(text.codePointAt(end))
            }
            val run = text.substring(start, end)
            result.append(if (georgian) run else UCharacter.toUpperCase(locale, run))
            start = end
        }
        // ICU can return an accented capital as a letter and a separate accent, which a font that
        // lacks one of the two draws out of place.
        return Normalizer.normalize(result, Normalizer.Form.NFC)
    }

    private fun isGeorgian(codePoint: Int): Boolean =
        Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.GEORGIAN
}

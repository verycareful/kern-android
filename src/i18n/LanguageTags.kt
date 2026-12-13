package dev.kern.i18n

import java.util.Locale

/**
 * BCP 47 tag handling that gives the same answer on every Android version and on the JVM.
 *
 * Java and Android still report some languages under their pre 1989 codes (`iw` for Hebrew, `in`
 * for Indonesian, `ji` for Yiddish) and which one a given [Locale] returns depends on the version.
 * Tags are therefore compared in the canonical form here and never through `Locale.getLanguage()`.
 */
internal object LanguageTags {

    private val OLD_LANGUAGE_CODES = mapOf("iw" to "he", "in" to "id", "ji" to "yi")

    /** Android resource folders for these languages are still named with the old code. */
    private val FOLDER_LANGUAGE_CODES = OLD_LANGUAGE_CODES.entries.associate { (old, current) -> current to old }

    private const val SCRIPT_LENGTH = 4
    private const val SHORT_CODE_LENGTH = 2

    /** [tag] as a well formed tag with the current language code, or an empty string if it is not one. */
    fun canonical(tag: String): String {
        val parsed = Locale.forLanguageTag(tag).toLanguageTag()
        if (parsed == "und") return ""
        val language = parsed.substringBefore('-')
        val current = OLD_LANGUAGE_CODES[language] ?: return parsed
        return current + parsed.removePrefix(language)
    }

    /** The pre 1989 code of [language], which some Android versions still report, or null. */
    fun oldCodeOf(language: String): String? = FOLDER_LANGUAGE_CODES[language]

    /** The language subtag of [tag], lower case. */
    fun languageOf(tag: String): String = canonical(tag).substringBefore('-')

    /**
     * The suffix of the `values-` folder that holds the text for [tag]. Android spells a plain
     * language or a language with a two letter region in its short form (`de`, `pt-rBR`) and
     * every other tag, including every three letter language, in the BCP 47 form (`b+pcm`).
     * Hebrew, Indonesian and Yiddish keep the folder names `iw`, `in` and `ji`.
     */
    fun resourceQualifier(tag: String): String {
        val parts = canonical(tag).split('-')
        require(parts.first().isNotEmpty()) { "Not a language tag: $tag" }
        val language = FOLDER_LANGUAGE_CODES[parts[0]] ?: parts[0]
        val script = parts.drop(1).firstOrNull { it.length == SCRIPT_LENGTH }
        val region = parts.drop(1).firstOrNull { it.length == SHORT_CODE_LENGTH }
        val short = language.length == SHORT_CODE_LENGTH && script == null
        return when {
            short && parts.size == 1 -> language
            short && region != null && parts.size == 2 -> "$language-r$region"
            else -> "b+" + (listOf(language) + parts.drop(1)).joinToString("+")
        }
    }
}

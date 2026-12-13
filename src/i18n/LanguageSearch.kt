package dev.kern.i18n

import java.text.Normalizer
import java.util.Locale

/** Finds languages by what a person types: an English name, a name in the language, or a tag. */
object LanguageSearch {

    private val MARKS = Regex("\\p{M}+")

    /** Lower case with accents removed, so `maori` finds Māori and `espanol` finds Español. */
    internal fun fold(text: String): String =
        Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

    /**
     * The languages in [languages] with a name, an endonym or a tag (the language's or a variant's)
     * that contains [query]. An empty query returns every language. Names that start with the query
     * come before names that only contain it, and the order of [languages] decides the rest.
     *
     * @param extraNames further names a language and its variants are known by, such as the ones
     *   shown in the interface language.
     */
    fun search(
        query: String,
        languages: List<Language> = Languages.all,
        extraNames: (Language) -> List<String> = { emptyList() },
    ): List<Language> {
        val wanted = fold(query)
        if (wanted.isEmpty()) return languages
        return languages
            .mapNotNull { language -> rank(language, wanted, extraNames(language))?.let { language to it } }
            .sortedBy { it.second }
            .map { it.first }
    }

    /** 0 when a name starts with [wanted], 1 when any searchable text contains it, null when none does. */
    private fun rank(language: Language, wanted: String, extraNames: List<String>): Int? {
        val names = listOfNotNull(language.englishName, language.endonym) + extraNames +
            language.variants.flatMap { listOfNotNull(it.englishName, it.endonym) }
        val tags = listOf(language.tag) + language.variants.map { it.tag }
        val folded = names.map(::fold)
        return when {
            folded.any { it.startsWith(wanted) } || tags.any { it.lowercase(Locale.ROOT) == wanted } -> 0
            folded.any { it.contains(wanted) } || tags.any { it.lowercase(Locale.ROOT).contains(wanted) } -> 1
            else -> null
        }
    }
}

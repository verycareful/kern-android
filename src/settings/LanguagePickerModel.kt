package dev.kern.settings

import dev.kern.i18n.AppLocale
import dev.kern.i18n.Language
import dev.kern.i18n.LanguageSearch
import dev.kern.i18n.LanguageTags
import dev.kern.i18n.Languages
import dev.kern.i18n.ReviewTier
import java.text.Collator
import java.util.Locale

/**
 * One line of the language picker that can be chosen.
 *
 * @param name the name in the language itself, or in English where none is on record.
 * @param localName the name in the interface language, or null where it would repeat [name].
 */
internal data class LanguageOption(
    val tag: String,
    val name: String,
    val localName: String?,
    val selected: Boolean,
    val lowConfidence: Boolean,
)

/** A language and the regional variants that open under it. */
internal data class LanguageEntry(val option: LanguageOption, val variants: List<LanguageOption>, val expanded: Boolean)

/**
 * What the picker shows.
 *
 * @param unlisted the stored tag when no language or variant in the picker stands for it.
 * @param interfaceLowConfidence true when the interface itself is in a language with a caveat.
 */
internal data class LanguagePickerState(
    val showSystemDefault: Boolean,
    val systemDefaultSelected: Boolean,
    val unlisted: String?,
    val interfaceLowConfidence: Boolean,
    val entries: List<LanguageEntry>,
)

private val WORD_BREAK = Regex("[^\\p{L}\\p{N}]+")

/**
 * [platformName], what the platform calls [tag] in the interface language, or [englishName] where
 * the platform has no name. It then answers with nothing or with codes: the bare language code at
 * the start, or the raw script or region code as a word. The comparison keeps case, so the Spanish
 * "de" in a name is not taken for the region `DE`.
 */
internal fun nameOrEnglish(platformName: String, tag: String, englishName: String): String {
    val parts = LanguageTags.canonical(tag).split('-')
    val language = parts.first()
    val codes = listOfNotNull(language, LanguageTags.oldCodeOf(language))
    val bareCode = codes.any { platformName == it || platformName.startsWith("$it (") }
    val words = platformName.split(WORD_BREAK)
    val rawSubtag = parts.drop(1).any { it in words }
    return if (platformName.isBlank() || bareCode || rawSubtag) englishName else platformName
}

/**
 * What the Settings row calls the language in use: the own name of the entry that stands for [tag]
 * (see [Languages.closest]), followed by the country where [tag] names one that the entry does not.
 * A tag no entry stands for is shown as it is.
 *
 * @param countryNames the platform's names for a country, best first.
 */
internal fun chosenLanguageName(
    tag: String,
    likelyScript: (String) -> String,
    countryNames: (region: String, languageTag: String) -> List<String>,
): String {
    val listed = Languages.closest(tag, likelyScript) ?: return tag
    val language = requireNotNull(Languages.find(listed))
    val variant = language.variants.firstOrNull { it.tag == listed }
    val name = if (variant == null) language.displayName else variant.endonym ?: variant.englishName
    val region = Locale.forLanguageTag(LanguageTags.canonical(tag)).country
    if (region.isEmpty() || region == Locale.forLanguageTag(listed).country) return name
    // The platform answers with the region code itself where it has no name for a country.
    val country = countryNames(region, listed).firstOrNull { it.isNotBlank() && it != region } ?: return name
    return "$name · $country"
}

/** The platform's names for [region]: in the language of [languageTag], then [uiLocale], then English. */
internal fun platformCountryNames(region: String, languageTag: String, uiLocale: Locale): List<String> {
    val country = Locale.Builder().setRegion(region).build()
    return listOf(Locale.forLanguageTag(languageTag), uiLocale, Locale.ENGLISH).map(country::getDisplayCountry)
}

/**
 * The language picker's content: the languages sorted by the name shown first, narrowed by a
 * search over every name and tag, with the language in use ticked.
 *
 * @param platformName the platform's name for a tag in [uiLocale].
 * @param likelyScript the script the platform assumes for a tag that names none.
 */
internal class LanguagePickerModel(
    private val uiLocale: Locale,
    platformName: (String) -> String,
    private val likelyScript: (String) -> String,
    private val languages: List<Language> = Languages.all,
) {
    private val localNames: Map<String, String> = buildMap {
        for (language in languages) {
            put(language.tag, nameOrEnglish(platformName(language.tag), language.tag, language.englishName))
            for (variant in language.variants) {
                put(variant.tag, nameOrEnglish(platformName(variant.tag), variant.tag, variant.englishName))
            }
        }
    }

    private val collator = Collator.getInstance(uiLocale)

    private val sorted: List<Language> = languages.sortedWith { a, b -> collator.compare(a.displayName, b.displayName) }

    /** True when the interface is in a language the registry gives a caveat. */
    private val interfaceLowConfidence: Boolean
        get() {
            val listed = Languages.closest(uiLocale.toLanguageTag(), likelyScript, languages) ?: return false
            val language = languages.firstOrNull { it.covers(listed) } ?: return false
            return language.review != ReviewTier.MACHINE
        }

    /**
     * @param query what is typed in the search field.
     * @param current the tag in use, as [AppLocale.current] reports it.
     * @param toggled the languages whose arrow the person has tapped, which reverses whether their
     *   variants show.
     */
    fun state(query: String, current: String, toggled: Set<String>): LanguagePickerState {
        val searching = LanguageSearch.fold(query).isNotEmpty()
        val systemDefault = current == AppLocale.SYSTEM_DEFAULT
        val ticked = Languages.closest(current, likelyScript, languages)
        return LanguagePickerState(
            showSystemDefault = !searching,
            systemDefaultSelected = systemDefault,
            unlisted = current.takeUnless { systemDefault || ticked != null || searching },
            interfaceLowConfidence = interfaceLowConfidence,
            entries = LanguageSearch.search(query, sorted, ::localNamesOf).map { entry(it, query, ticked, toggled) },
        )
    }

    private fun entry(language: Language, query: String, ticked: String?, toggled: Set<String>): LanguageEntry {
        val flagged = language.review != ReviewTier.MACHINE
        val base = option(language.tag, language.displayName, ticked, flagged)
        val variants = language.variants.map { option(it.tag, it.endonym ?: it.englishName, ticked, flagged) }
        // A search the language itself does not answer was answered by one of its variants.
        val alone = language.copy(variants = emptyList())
        val onlyVariantMatches = LanguageSearch.search(query, listOf(alone), ::localNamesOf).isEmpty()
        val openByDefault = onlyVariantMatches || variants.any { it.selected }
        return LanguageEntry(base, variants, expanded = openByDefault != (language.tag in toggled))
    }

    private fun option(tag: String, name: String, ticked: String?, lowConfidence: Boolean) = LanguageOption(
        tag = tag,
        name = name,
        localName = localNames.getValue(tag).takeUnless { it.equals(name, ignoreCase = true) },
        selected = tag == ticked,
        lowConfidence = lowConfidence,
    )

    private fun localNamesOf(language: Language): List<String> =
        (listOf(language.tag) + language.variants.map { it.tag }).map(localNames::getValue)
}

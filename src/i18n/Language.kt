package dev.kern.i18n

import java.util.Locale

/** The direction a language is written in. */
enum class TextDirection { LTR, RTL }

/** How far the text of a language has been checked. */
enum class ReviewTier {
    /** Read by a person who knows the language. */
    REVIEWED,

    /** Machine translated, for a language with plenty of written material to learn from. */
    MACHINE,

    /** Machine translated, for a language with little written material: more likely to read oddly. */
    MACHINE_LOW,
}

/**
 * A regional form of a [Language] that the picker lists. A variant has its own resource folder
 * only where its text differs from the base; every other variant shows the base text.
 *
 * @param tag BCP 47 tag the person picked.
 * @param endonym the name in the variant's own language, or null where none is on record.
 */
data class LanguageVariant(val tag: String, val englishName: String, val endonym: String?) {
    /**
     * The tag the app applies. Android picks resource folders by language code, so a variant whose
     * language code differs from its base (Tosk `als` under `sq`) has to be applied as the base.
     */
    internal fun appliedAs(base: Language): String =
        if (LanguageTags.languageOf(tag) == LanguageTags.languageOf(base.tag)) tag else base.tag
}

/**
 * One language the app can be shown in.
 *
 * @param tag BCP 47 tag, which is also the name of its resource folder once translated.
 * @param script ISO 15924 code of the script the app text is written in.
 * @param endonym the name in the language itself, or null where none is on record.
 */
data class Language(
    val tag: String,
    val script: String,
    val review: ReviewTier,
    val englishName: String,
    val endonym: String?,
    val variants: List<LanguageVariant> = emptyList(),
) {
    val direction: TextDirection get() = if (script in RTL_SCRIPTS) TextDirection.RTL else TextDirection.LTR

    /** The name the picker shows first: the language's own where known. */
    val displayName: String get() = endonym ?: englishName

    /** The `values-` suffix of this language's resource folder. */
    val resourceQualifier: String get() = LanguageTags.resourceQualifier(tag)

    val locale: Locale get() = Locale.forLanguageTag(tag)

    /** True when [other] names this language or one of its variants. */
    fun covers(other: String): Boolean {
        val wanted = LanguageTags.canonical(other)
        return LanguageTags.canonical(tag) == wanted || variants.any { LanguageTags.canonical(it.tag) == wanted }
    }

    /** The tag to apply for [chosen], this language's own tag or one of its variants. */
    fun appliedTag(chosen: String): String {
        val wanted = LanguageTags.canonical(chosen)
        val variant = variants.firstOrNull { LanguageTags.canonical(it.tag) == wanted }
        return variant?.appliedAs(this) ?: tag
    }

    companion object {
        /** ISO 15924 codes of the right to left scripts the registry uses. */
        val RTL_SCRIPTS = setOf("Arab", "Hebr", "Thaa")
    }
}

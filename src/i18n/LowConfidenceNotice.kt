package dev.kern.i18n

/**
 * The first-launch question for a phone set to a language whose machine translation is the least
 * trustworthy: keep it, or use English. It is asked once per language and only for the phone's
 * own language, never for one the person picked.
 */
object LowConfidenceNotice {

    /**
     * The language to ask about, or null where there is nothing to ask.
     *
     * @param chosen the stored choice, as [AppLocale.current] reports it.
     * @param phoneTag the language tag of the phone.
     * @param answeredTag the tag of the language the person last answered for, or empty.
     * @param likelyScript the script the platform assumes for a tag that names none.
     */
    fun languageToAsk(
        chosen: String,
        phoneTag: String,
        answeredTag: String,
        likelyScript: (String) -> String,
    ): Language? {
        if (chosen != AppLocale.SYSTEM_DEFAULT) return null
        val listed = Languages.closest(phoneTag, likelyScript) ?: return null
        val language = Languages.find(listed) ?: return null
        if (language.review != ReviewTier.LOWEST_CONFIDENCE) return null
        return language.takeUnless { it.tag == answeredTag }
    }
}

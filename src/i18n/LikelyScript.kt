package dev.kern.i18n

import android.icu.util.ULocale

/** The script the platform assumes for [tag], or an empty string where it has no assumption. */
internal fun likelyScript(tag: String): String = ULocale.addLikelySubtags(ULocale.forLanguageTag(tag)).script

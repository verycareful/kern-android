package dev.kern.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.util.Locale

/**
 * The language the app is shown in, which may differ from the language of the phone.
 *
 * Where the system has a per app language (Android 13 and later) it is the only place the choice
 * is kept, so the picker here and the system's own per app language screen cannot disagree. Below
 * that the choice is kept in private preferences. On every version [wrap] applies the stored
 * choice when an Activity starts: the system puts a language it has no framework data for after
 * the phone's own, so the app would keep reading its default text and its left to right layout.
 * An empty tag means the language of the phone.
 *
 * What is kept is the tag as picked, here or on the system's screen, including a variant the app
 * has to apply as its base (see [Language.appliedTag]). The picker ticks that pick, and the
 * mapping to the applied tag is made every time the choice is read. A tag the app does not list keeps its
 * country when applied, under the base's language code where that differs (see
 * [Languages.underBaseCode]). One can come from the system's screen, which offers countries of its
 * own under a listed language (`sq-AL`), as well as from a tool or an older list.
 */
object AppLocale {

    /** The tag that stands for the language of the phone. */
    const val SYSTEM_DEFAULT = ""

    private const val PREFS_NAME = "kern_language"
    private const val KEY_TAG = "language_tag"
    private const val KEY_LOW_CONFIDENCE_ANSWERED = "low_confidence_answered"

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    private fun hasSystemPerAppLocale(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The tag as picked, or [SYSTEM_DEFAULT]: a variant stays the variant. */
    fun picked(context: Context): String = if (hasSystemPerAppLocale()) systemTag(context) else storedTag(context)

    /** The applied tag of the language in use, or [SYSTEM_DEFAULT]. */
    fun current(context: Context): String {
        val stored = picked(context)
        return Languages.find(stored)?.appliedTag(stored) ?: Languages.underBaseCode(stored)
    }

    /**
     * Switches the app to [chosen], a tag from [Languages] or [SYSTEM_DEFAULT], and restarts
     * [activity] so every screen is drawn in it.
     *
     * @throws IllegalArgumentException if [chosen] is not in [Languages].
     */
    fun set(activity: Activity, chosen: String) {
        require(chosen == SYSTEM_DEFAULT || Languages.find(chosen) != null) { "Not a language the app offers: $chosen" }
        if (chosen == picked(activity)) return
        if (hasSystemPerAppLocale()) {
            localeManager(activity).applicationLocales = LocaleList.forLanguageTags(chosen)
        } else {
            preferences(activity).edit().putString(KEY_TAG, chosen).commit()
            activity.recreate()
        }
    }

    /**
     * [base] with the chosen language applied, for an Activity's `attachBaseContext`. It also makes
     * the language the default for number and date formatting, which a different context alone
     * does not do.
     */
    fun wrap(base: Context): Context {
        val locales = chosenLocales(base)
        LocaleList.setDefault(locales ?: base.resources.configuration.locales)
        return if (locales == null) base else withLocales(base, locales)
    }

    /**
     * [base] with the chosen language applied, for reading a string outside an Activity: the
     * Application context carries the phone's language, not the app's. Unlike [wrap] it leaves
     * the default locale alone.
     */
    fun localized(base: Context): Context = chosenLocales(base)?.let { withLocales(base, it) } ?: base

    /** The locales to apply over those of [base], or null when the app follows the phone and the phone's do. */
    private fun chosenLocales(base: Context): LocaleList? =
        current(base).takeUnless { it == SYSTEM_DEFAULT }?.let(LocaleList::forLanguageTags) ?: phoneLocalesUnderBase(base)

    /**
     * The phone's languages with the first under its base's code, or null where it has a folder of
     * its own code. Android does not know that Tosk is shown in Albanian text or Comorian in
     * Swahili, and would show such a phone the default English.
     */
    private fun phoneLocalesUnderBase(base: Context): LocaleList? {
        val phone = base.resources.configuration.locales
        if (phone.isEmpty) return null
        val first = phone[0].toLanguageTag()
        val applied = Languages.underBaseCode(first)
        if (applied == first) return null
        val rest = (1 until phone.size()).map { phone[it] }
        return LocaleList(*(listOf(Locale.forLanguageTag(applied)) + rest).distinct().toTypedArray())
    }

    private fun withLocales(base: Context, locales: LocaleList): Context {
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocales(locales)
        return base.createConfigurationContext(configuration)
    }

    /** The tag of the language the person last answered the low confidence question for, or empty. */
    fun lowConfidenceAnswered(context: Context): String =
        preferences(context).getString(KEY_LOW_CONFIDENCE_ANSWERED, "").orEmpty()

    /** Records that the low confidence question was answered for the language [tag]. */
    fun answerLowConfidence(context: Context, tag: String) {
        preferences(context).edit().putString(KEY_LOW_CONFIDENCE_ANSWERED, tag).apply()
    }

    /**
     * Hands a language chosen on Android 12 or earlier to the system after an upgrade to Android
     * 13, so the choice survives it. Does nothing where there is nothing to hand over.
     */
    fun migrateToSystem(context: Context) {
        if (!hasSystemPerAppLocale()) return
        val preferences = preferences(context)
        val stored = preferences.getString(KEY_TAG, SYSTEM_DEFAULT).orEmpty()
        if (stored.isEmpty()) return
        if (systemTag(context).isEmpty()) {
            localeManager(context).applicationLocales = LocaleList.forLanguageTags(stored)
        }
        preferences.edit().remove(KEY_TAG).commit()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun systemTag(context: Context): String {
        val locales = localeManager(context).applicationLocales
        return if (locales.isEmpty) SYSTEM_DEFAULT else locales[0].toLanguageTag()
    }

    private fun storedTag(context: Context): String = preferences(context).getString(KEY_TAG, SYSTEM_DEFAULT).orEmpty()

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun localeManager(context: Context): LocaleManager =
        requireNotNull(context.getSystemService(LocaleManager::class.java)) { "No LocaleManager" }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

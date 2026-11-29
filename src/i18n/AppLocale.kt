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

/**
 * The language the app is shown in, which may differ from the language of the phone.
 *
 * Where the system has a per app language (Android 13 and later) it is the only place the choice
 * is kept, so the picker here and the system's own per app language screen cannot disagree. Below
 * that the choice is kept in private preferences. On every version [wrap] applies the stored
 * choice when an Activity starts: the system puts a language it has no framework data for after
 * the phone's own, so the app would keep reading its default text and its left to right layout.
 * The stored tag is the one [Language.appliedTag] returned, and an empty tag means the language
 * of the phone.
 */
object AppLocale {

    /** The tag that stands for the language of the phone. */
    const val SYSTEM_DEFAULT = ""

    private const val PREFS_NAME = "kern_language"
    private const val KEY_TAG = "language_tag"

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    private fun hasSystemPerAppLocale(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The applied tag of the language in use, or [SYSTEM_DEFAULT]. */
    fun current(context: Context): String =
        if (hasSystemPerAppLocale()) systemTag(context) else storedTag(context)

    /**
     * Switches the app to [chosen], a tag from [Languages] or [SYSTEM_DEFAULT], and restarts
     * [activity] so every screen is drawn in it.
     *
     * @throws IllegalArgumentException if [chosen] is not in [Languages].
     */
    fun set(activity: Activity, chosen: String) {
        val tag = applied(chosen)
        if (tag == current(activity)) return
        if (hasSystemPerAppLocale()) {
            localeManager(activity).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            preferences(activity).edit().putString(KEY_TAG, tag).commit()
            activity.recreate()
        }
    }

    /**
     * [base] with the chosen language applied, for an Activity's `attachBaseContext`. It also makes
     * the language the default for number and date formatting, which a different context alone
     * does not do.
     */
    fun wrap(base: Context): Context {
        val tag = current(base)
        if (tag == SYSTEM_DEFAULT) {
            LocaleList.setDefault(base.resources.configuration.locales)
            return base
        }
        val locales = LocaleList.forLanguageTags(tag)
        LocaleList.setDefault(locales)
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocales(locales)
        return base.createConfigurationContext(configuration)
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

    private fun applied(chosen: String): String {
        if (chosen == SYSTEM_DEFAULT) return SYSTEM_DEFAULT
        val language = requireNotNull(Languages.find(chosen)) { "Not a language the app offers: $chosen" }
        return language.appliedTag(chosen)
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

package dev.kern.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import android.view.View
import androidx.activity.ComponentActivity
import dev.kern.R
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PREFS = "kern_language"
private const val KEY = "language_tag"

/** Android 12 and earlier: the choice is kept by the app and applied when an Activity starts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 32])
class AppLocaleTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val originalDefault = Locale.getDefault()

    @After
    fun restoreDefault() = Locale.setDefault(originalDefault)

    private fun activity(): ComponentActivity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()

    private fun wrappedLocale(): Locale = AppLocale.wrap(context).resources.configuration.locales[0]

    @Test
    fun with_no_choice_the_context_is_left_alone() {
        assertEquals(AppLocale.SYSTEM_DEFAULT, AppLocale.current(context))
        assertSame(context, AppLocale.wrap(context))
    }

    @Test
    @Config(qualifiers = "b+swb+KM")
    fun a_phone_in_a_language_shown_in_anothers_text_gets_that_text() {
        assertEquals(AppLocale.SYSTEM_DEFAULT, AppLocale.current(context))
        assertEquals(Locale.forLanguageTag("sw-KM"), wrappedLocale())
        val swahili = AppLocale.localized(context).getString(R.string.editor_save_failed)
        assertEquals("Imeshindwa kuhifadhi", swahili)
    }

    @Test
    fun a_chosen_language_is_applied_to_the_context_and_to_formatting() {
        AppLocale.set(activity(), "de-AT")
        assertEquals("de-AT", AppLocale.current(context))
        assertEquals(Locale.forLanguageTag("de-AT"), wrappedLocale())
        assertEquals(Locale.forLanguageTag("de-AT"), Locale.getDefault())
    }

    @Test
    fun localized_applies_the_chosen_language_and_leaves_formatting_alone() {
        AppLocale.set(activity(), "de-AT")
        val before = Locale.getDefault()
        assertEquals(Locale.forLanguageTag("de-AT"), AppLocale.localized(context).resources.configuration.locales[0])
        assertEquals(before, Locale.getDefault())
    }

    @Test
    fun localized_leaves_the_context_alone_with_no_choice() {
        assertSame(context, AppLocale.localized(context))
    }

    @Test
    fun a_three_letter_language_is_applied() {
        AppLocale.set(activity(), "pcm")
        assertEquals(Locale.forLanguageTag("pcm"), wrappedLocale())
    }

    @Test
    fun a_script_tag_is_applied_with_its_script() {
        AppLocale.set(activity(), "sr-Latn")
        assertEquals("Latn", wrappedLocale().script)
    }

    @Test
    fun a_variant_with_another_language_code_is_applied_as_its_base_and_kept_as_picked() {
        AppLocale.set(activity(), "als")
        assertEquals("als", AppLocale.picked(context))
        assertEquals("sq", AppLocale.current(context))
        assertEquals(Locale.forLanguageTag("sq"), wrappedLocale())
    }

    @Test
    fun the_base_language_can_be_picked_after_its_variant() {
        AppLocale.set(activity(), "als")
        AppLocale.set(activity(), "sq")
        assertEquals("sq", AppLocale.picked(context))
    }

    @Test
    fun a_right_to_left_language_flips_the_layout_direction() {
        AppLocale.set(activity(), "ar")
        assertEquals(View.LAYOUT_DIRECTION_RTL, AppLocale.wrap(context).resources.configuration.layoutDirection)
        AppLocale.set(activity(), "de")
        assertEquals(View.LAYOUT_DIRECTION_LTR, AppLocale.wrap(context).resources.configuration.layoutDirection)
    }

    @Test
    fun going_back_to_the_system_language_restores_it() {
        val system = context.resources.configuration.locales[0]
        AppLocale.set(activity(), "ja")
        AppLocale.wrap(context)
        AppLocale.set(activity(), AppLocale.SYSTEM_DEFAULT)
        assertSame(context, AppLocale.wrap(context))
        assertEquals(system, Locale.getDefault())
    }

    @Test
    fun a_language_the_app_does_not_offer_is_refused_and_nothing_is_stored() {
        assertThrows(IllegalArgumentException::class.java) { AppLocale.set(activity(), "xx") }
        assertEquals(AppLocale.SYSTEM_DEFAULT, AppLocale.current(context))
    }

    @Test
    fun the_answer_to_the_low_confidence_question_is_kept_and_starts_empty() {
        assertEquals("", AppLocale.lowConfidenceAnswered(context))
        AppLocale.answerLowConfidence(context, "gil")
        assertEquals("gil", AppLocale.lowConfidenceAnswered(context))
    }

    @Test
    fun the_choice_survives_a_new_process() {
        AppLocale.set(activity(), "ta-LK")
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        assertEquals("ta-LK", stored)
    }
}

/** Android 13 and later: the system keeps the choice, and a choice made on 12 is handed over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 35])
class AppLocaleSystemTest {

    private val originalDefault = Locale.getDefault()

    @After
    fun restoreDefault() = Locale.setDefault(originalDefault)

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(LocaleManager::class.java)
    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Test
    fun the_system_choice_is_applied_to_the_context_and_to_formatting() {
        manager.applicationLocales = LocaleList.forLanguageTags("pcm")
        val locales = AppLocale.wrap(context).resources.configuration.locales
        assertEquals(listOf(Locale.forLanguageTag("pcm")), (0 until locales.size()).map { locales[it] })
        assertEquals(Locale.forLanguageTag("pcm"), Locale.getDefault())
    }

    @Test
    fun with_no_system_choice_the_context_is_left_alone() {
        assertSame(context, AppLocale.wrap(context))
    }

    @Test
    fun current_reads_the_system_choice() {
        manager.applicationLocales = LocaleList.forLanguageTags("fr-CA")
        assertEquals("fr-CA", AppLocale.current(context))
        manager.applicationLocales = LocaleList.getEmptyLocaleList()
        assertEquals(AppLocale.SYSTEM_DEFAULT, AppLocale.current(context))
    }

    @Test
    fun a_variant_picked_on_the_system_screen_reads_as_its_base() {
        for ((picked, base) in listOf("als" to "sq", "hyw" to "hy", "pbu" to "ps", "qwh" to "quz")) {
            manager.applicationLocales = LocaleList.forLanguageTags(picked)
            assertEquals(picked, base, AppLocale.current(context))
            assertEquals(picked, Locale.forLanguageTag(base), AppLocale.wrap(context).resources.configuration.locales[0])
        }
    }

    @Test
    fun a_variant_picked_in_the_app_is_kept_as_picked_and_read_as_its_base() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().get()
        AppLocale.set(activity, "als")
        assertEquals("als", manager.applicationLocales.toLanguageTags())
        assertEquals("als", AppLocale.picked(context))
        assertEquals("sq", AppLocale.current(context))
        AppLocale.set(activity, "sq")
        assertEquals("sq", manager.applicationLocales.toLanguageTags())
    }

    @Test
    fun reading_a_variant_leaves_the_system_choice_as_picked() {
        manager.applicationLocales = LocaleList.forLanguageTags("als")
        AppLocale.wrap(context)
        assertEquals("als", manager.applicationLocales.toLanguageTags())
    }

    @Test
    fun a_country_of_a_variant_with_another_language_code_reads_under_the_base_code() {
        for ((picked, read) in listOf("als-AL" to "sq-AL", "tl-PH" to "fil-PH")) {
            manager.applicationLocales = LocaleList.forLanguageTags(picked)
            assertEquals(picked, read, AppLocale.current(context))
            assertEquals(picked, Locale.forLanguageTag(read), AppLocale.wrap(context).resources.configuration.locales[0])
        }
    }

    @Test
    fun a_country_picked_on_the_system_screen_is_kept() {
        manager.applicationLocales = LocaleList.forLanguageTags("sq-AL")
        assertEquals("sq-AL", AppLocale.current(context))
    }

    @Test
    fun a_system_choice_the_app_does_not_list_is_applied_unchanged() {
        manager.applicationLocales = LocaleList.forLanguageTags("de-LU")
        assertEquals("de-LU", AppLocale.current(context))
        assertEquals(Locale.forLanguageTag("de-LU"), AppLocale.wrap(context).resources.configuration.locales[0])
    }

    @Test
    fun a_choice_made_before_the_upgrade_is_handed_to_the_system() {
        prefs.edit().putString(KEY, "ta").commit()
        AppLocale.migrateToSystem(context)
        assertEquals("ta", AppLocale.current(context))
        assertEquals(null, prefs.getString(KEY, null))
    }

    @Test
    fun a_choice_already_made_in_the_system_is_not_overwritten() {
        manager.applicationLocales = LocaleList.forLanguageTags("hi")
        prefs.edit().putString(KEY, "ta").commit()
        AppLocale.migrateToSystem(context)
        assertEquals("hi", AppLocale.current(context))
        assertEquals(null, prefs.getString(KEY, null))
    }

    @Test
    fun with_nothing_stored_nothing_happens() {
        AppLocale.migrateToSystem(context)
        assertEquals(AppLocale.SYSTEM_DEFAULT, AppLocale.current(context))
    }
}

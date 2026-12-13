package dev.kern.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.MainActivity
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.ui.SectionLabel
import dev.kern.test.R as TestR
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The platform side of the language switch, which the JVM tests cannot show: which tags the
 * system accepts, which resource folders they select, and that [AppLocale.set] changes the
 * language of a running [MainActivity] and the process default for formatting.
 *
 * The probe string `locale_probe` exists in `tests/instrumented/res`, one folder per tag.
 */
@RunWith(AndroidJUnit4::class)
class AppLocaleInstrumentedTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val target: Context get() = instrumentation.targetContext

    @After
    fun backToSystemLanguage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            target.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        } else {
            target.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun probe(tag: String): String {
        val configuration = Configuration(instrumentation.context.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags(tag))
        return instrumentation.context.createConfigurationContext(configuration).getString(TestR.string.locale_probe)
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(POLL_MS)
        }
        fail("Timed out waiting for $what")
    }

    /**
     * Waits until [tag] is the chosen language. From Android 13 the system keeps the choice and
     * relaunches the activity on its own schedule, which [ActivityScenario] does not follow, so
     * the stored choice is what is waited on. Below that [AppLocale.set] recreates the activity.
     */
    private fun awaitLanguage(scenario: ActivityScenario<MainActivity>, tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            waitFor("the system to keep $tag") { AppLocale.current(target) == tag }
            return
        }
        var seen = ""
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            scenario.onActivity { seen = it.resources.configuration.locales.toLanguageTags() }
            if (seen.substringBefore(',') == tag) return
            Thread.sleep(POLL_MS)
        }
        fail("Timed out waiting for $tag: the activity shows $seen")
    }

    /** Stores [tag] as the chosen language the way the version of Android in use keeps it. */
    private fun choose(tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            target.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
            waitFor("the system to keep $tag") { AppLocale.current(target) == LanguageTags.canonical(tag) }
        } else {
            target.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("language_tag", tag).commit()
        }
    }

    @Test
    fun every_registry_language_is_applied_first_with_its_direction() {
        val wrong = mutableListOf<String>()
        for (language in Languages.all) {
            val tag = language.appliedTag(language.tag)
            choose(tag)
            val configuration = AppLocale.wrap(target).resources.configuration
            val first = configuration.locales[0].toLanguageTag()
            val rtl = configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            if (LanguageTags.canonical(first) != LanguageTags.canonical(tag) || rtl != (language.direction == TextDirection.RTL)) {
                wrong += "$tag: first=$first rtl=$rtl"
            }
        }
        assertEquals("languages not applied as the registry says: $wrong", emptyList<String>(), wrong)
    }

    @Test
    fun a_chosen_language_selects_its_folder_whatever_the_system_puts_first() {
        for (tag in listOf("pcm", "tpi", "bi", "ckb", "kab", "he", "id", "zh-Hans", "yue-Hant", "sr-Latn")) {
            choose(tag)
            val configuration = AppLocale.wrap(target).resources.configuration
            val text = instrumentation.context.createConfigurationContext(configuration).getString(TestR.string.locale_probe)
            assertEquals("text for $tag", tag, text)
        }
    }

    @Test
    fun every_probe_tag_selects_its_own_folder() {
        val probes = listOf(
            "pcm", "tpi", "bi", "mos", "kab", "ckb", "fil", "he", "id", "nb", "zh-Hans", "yue-Hant", "sr-Latn",
        )
        for (tag in probes) assertEquals("folder for $tag", tag, probe(tag))
    }

    @Test
    fun the_old_language_codes_select_the_current_folders() {
        assertEquals("he", probe("iw"))
        assertEquals("id", probe("in"))
    }

    @Test
    fun a_variant_selects_the_folder_of_its_base_language() {
        assertEquals("de", probe(Languages.find("de-CH")!!.appliedTag("de-CH")))
        assertEquals("es", probe(Languages.find("es-029")!!.appliedTag("es-029")))
        assertEquals("sq", probe(Languages.find("als")!!.appliedTag("als")))
    }

    @Test
    fun the_registry_names_the_folder_the_platform_resolves() {
        val folders = mapOf(
            "pcm" to "b+pcm", "tpi" to "b+tpi", "bi" to "bi", "he" to "iw", "id" to "in", "nb" to "nb",
            "zh-Hans" to "b+zh+Hans", "yue-Hant" to "b+yue+Hant", "sr-Latn" to "b+sr+Latn", "ckb" to "b+ckb",
        )
        for ((tag, folder) in folders) assertEquals(tag, folder, Languages.find(tag)!!.resourceQualifier)
    }

    @Test
    fun set_changes_the_language_and_the_formatting_default_of_the_app() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { AppLocale.set(it, "pcm") }
            awaitLanguage(scenario, "pcm")
        }
        assertEquals("pcm", AppLocale.current(target))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals("pcm", it.resources.configuration.locales[0].toLanguageTag())
                assertEquals("pcm", Locale.getDefault().toLanguageTag())
            }
        }
    }

    @Test
    fun a_new_activity_starts_in_the_chosen_language_and_keeps_it_across_a_recreate() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { AppLocale.set(it, "ta-LK") }
            awaitLanguage(scenario, "ta-LK")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertEquals("ta-LK", it.resources.configuration.locales[0].toLanguageTag()) }
            scenario.recreate()
            scenario.onActivity { assertEquals("ta-LK", it.resources.configuration.locales[0].toLanguageTag()) }
        }
    }

    @Test
    fun a_section_label_is_capitalised_by_the_language_chosen_in_kern() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { AppLocale.set(it, "tr") }
            awaitLanguage(scenario, "tr")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { KernTheme { SectionLabel("izinler") } } }
            compose.onNodeWithText("İZİNLER").assertIsDisplayed()
        }
    }

    @Test
    fun a_right_to_left_language_flips_the_layout_of_a_new_activity() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { AppLocale.set(it, "ar") }
            awaitLanguage(scenario, "ar")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals(View.LAYOUT_DIRECTION_RTL, it.resources.configuration.layoutDirection)
            }
        }
    }

    @Test
    fun a_variant_applied_as_its_base_is_kept_as_picked() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { AppLocale.set(it, "als") }
            waitFor("the choice to keep als") { AppLocale.picked(target) == "als" }
        }
        assertEquals("sq", AppLocale.current(target))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals("sq", it.resources.configuration.locales[0].toLanguageTag())
                assertEquals("sq", Locale.getDefault().toLanguageTag())
            }
        }
    }

    @Test
    fun the_platform_applies_the_language_through_the_path_of_its_version() {
        val perAppApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { AppLocale.set(it, "de-AT") }
            awaitLanguage(scenario, "de-AT")
        }
        val kept = target.getSharedPreferences("kern_language", Context.MODE_PRIVATE).getString("language_tag", null)
        assertEquals(if (perAppApi) null else "de-AT", kept)
    }

    private companion object {
        const val PREFS = "kern_language"
        const val SETTLE_MS = 1_500L
        const val WAIT_MS = 10_000L
        const val POLL_MS = 100L
    }
}

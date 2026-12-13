package dev.kern.i18n

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.kern.MainActivity
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What Android 13 and later make of the app's language list and of a choice made on their screen. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class LocaleConfigInstrumentedTest {

    private val target: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager get() = target.getSystemService(LocaleManager::class.java)

    @After
    fun backToSystemLanguage() {
        manager.applicationLocales = LocaleList.getEmptyLocaleList()
    }

    @Test
    fun the_system_reads_every_listed_language() {
        val config = LocaleConfig(target)
        assertEquals(LocaleConfig.STATUS_SUCCESS, config.status)
        val read = requireNotNull(config.supportedLocales)
        val registry = Languages.all.flatMap { language -> listOf(language.tag) + language.variants.map { it.tag } }
        assertEquals(
            registry.map { Locale.forLanguageTag(it).toLanguageTag() }.sorted(),
            (0 until read.size()).map { read[it].toLanguageTag() }.sorted(),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun the_system_reads_English_as_the_language_of_the_default_strings() {
        assertEquals("en", LocaleConfig(target).defaultLocale?.toLanguageTag())
    }

    @Test
    fun a_variant_stored_by_the_system_shows_the_app_as_its_base() {
        manager.applicationLocales = LocaleList.forLanguageTags("als")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val deadline = System.currentTimeMillis() + WAIT_MS
            var shown = ""
            while (System.currentTimeMillis() < deadline && shown != "sq") {
                scenario.onActivity { shown = it.resources.configuration.locales.toLanguageTags() }
                if (shown != "sq") Thread.sleep(POLL_MS)
            }
            assertEquals("sq", shown)
            assertEquals("sq", AppLocale.current(target))
        }
        assertEquals("als", manager.applicationLocales.toLanguageTags())
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val POLL_MS = 100L
    }
}

package dev.kern.i18n

import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Relative times on the device's own date data, with the default locale set to the app's language
 * as Kern sets it: the platform's data lacks many of the languages, and what it falls back to
 * depends on the default locale and the Android version.
 */
@RunWith(AndroidJUnit4::class)
class RelativeTimeInstrumentedTest {

    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 11, 29, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val savedDefault = Locale.getDefault()
    private val rootForm = Regex("""^[-+]|\bM\d{1,2}\b""")

    @After
    fun restoreDefault() = Locale.setDefault(savedDefault)

    private fun resources(locale: Locale): Resources {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        return base.createConfigurationContext(configuration).resources
    }

    private fun texts(tag: String): List<String> {
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val resources = resources(locale)
        val minute = 60_000L
        val day = 24 * 60 * minute
        return listOf(
            now, now - 20 * minute, now - 6 * 60 * minute, now - day - 5 * minute, now - 2 * day,
            now - 10 * day, now + 20 * minute, now + day + 5 * minute,
        ).map { RelativeTime.format(it, now, resources, locale, zone) }
    }

    @Test
    fun no_language_shows_the_platform_fallback_symbols() {
        val failures = Languages.all.flatMap { language ->
            texts(language.tag).filter { rootForm.containsMatchIn(it) }.map { "${language.tag}: $it" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun moore_reads_in_its_own_words_with_an_iso_date() {
        val texts = texts("mos")
        assertEquals("Masã", texts[0])
        assertEquals("Minit 20 sẽn loogã", texts[1])
        assertEquals("Zaame", texts[3])
        assertEquals("2026-11-19", texts[5])
    }

    @Test
    fun a_language_with_platform_month_names_keeps_them() {
        listOf("bm", "de", "ja").forEach {
            val date = texts(it)[5]
            assertFalse("$it: $date", date.startsWith("2026-"))
        }
    }
}

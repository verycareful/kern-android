package dev.kern.i18n

import android.content.res.Configuration
import android.content.res.Resources
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35])
class RelativeTimeTest {

    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 11, 29, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val tenDaysAgo = ago(10 * 24 * 60)
    private val lastYear = ZonedDateTime.of(2025, 11, 3, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun ago(minutes: Long) = now - minutes * 60_000

    private fun resources(locale: Locale): Resources {
        val base = RuntimeEnvironment.getApplication()
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(locale)
        return base.createConfigurationContext(configuration).resources
    }

    private fun text(time: Long, locale: Locale = Locale.ENGLISH, at: Long = now) =
        RelativeTime.format(time, at, resources(locale), locale, zone)

    @Test
    fun under_a_minute_reads_as_now() {
        assertEquals("Now", text(now - 30_000))
        assertEquals("Now", text(now))
        assertEquals("Now", text(now + 30_000))
    }

    @Test
    fun minutes_hours_and_days_are_counted_in_the_unit_that_fits() {
        assertEquals("1 minute ago", text(ago(1)))
        assertEquals("59 minutes ago", text(ago(59)))
        assertEquals("1 hour ago", text(ago(60)))
        assertEquals("23 hours ago", text(ago(23 * 60 + 59)))
        assertEquals("3 days ago", text(ago(3 * 24 * 60)))
        assertEquals("6 days ago", text(ago(6 * 24 * 60)))
    }

    @Test
    fun the_day_before_reads_as_yesterday() {
        assertEquals("Yesterday", text(ago(24 * 60 + 5)))
    }

    @Test
    fun a_week_or_more_ago_is_a_short_date_with_the_year_only_when_it_differs() {
        assertEquals("Nov 22", text(ago(7 * 24 * 60)))
        assertEquals("Nov 19", text(tenDaysAgo))
        assertEquals("Nov 3, 2025", text(lastYear))
    }

    @Test
    fun a_time_ahead_reads_the_same_way_pointing_forward() {
        assertEquals("In 1 minute", text(now + 60_000))
        assertEquals("In 5 minutes", text(now + 5 * 60_000))
        assertEquals("In 3 hours", text(now + 3 * 3_600_000))
        assertEquals("Tomorrow", text(now + 25 * 3_600_000))
        assertEquals("In 3 days", text(now + 3 * 24 * 3_600_000))
        assertEquals("Dec 9", text(now + 10 * 24 * 3_600_000))
    }

    @Test
    fun the_words_follow_the_language_given() {
        assertEquals("Vor 5 Minuten", text(ago(5), Locale.GERMAN))
        assertEquals("Gestern", text(ago(24 * 60 + 5), Locale.GERMAN))
        assertEquals("In 2 Stunden", text(now + 2 * 3_600_000, Locale.GERMAN))
        assertNotEquals(text(ago(5)), text(ago(5), Locale.forLanguageTag("ta")))
        assertNotEquals(text(tenDaysAgo), text(tenDaysAgo, Locale.forLanguageTag("ja")))
    }

    @Test
    fun a_language_without_platform_date_data_still_gets_its_own_words() {
        val mooré = Locale.forLanguageTag("mos")
        listOf(now, ago(20), ago(6 * 60), ago(24 * 60 + 5), ago(2 * 24 * 60), now + 20 * 60_000).forEach {
            val text = text(it, mooré)
            assertNotEquals(text(it), text)
            assertFalse(text, text.startsWith("-") || text.startsWith("+"))
        }
    }

    @Test
    fun a_language_without_platform_month_names_gets_an_iso_date() {
        val mooré = Locale.forLanguageTag("mos")
        assertEquals("2026-11-19", text(tenDaysAgo, mooré))
        assertEquals("2025-11-03", text(lastYear, mooré))
    }

    @Test
    fun a_language_the_platform_has_month_names_for_keeps_them() {
        listOf("de", "in", "iw", "nb", "zh-Hant", "sr-Latn", "uz-Cyrl", "fil").forEach {
            val text = text(tenDaysAgo, Locale.forLanguageTag(it))
            assertFalse("$it: $text", text.startsWith("2026-"))
        }
    }

    @Test
    fun the_day_is_the_day_in_the_zone_given() {
        val lateEvening = ZonedDateTime.of(2026, 11, 28, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        val earlyMorning = ZonedDateTime.of(2026, 11, 29, 0, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("1 hour ago", text(lateEvening, at = earlyMorning))
        val twoDays = ZonedDateTime.of(2026, 11, 27, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("2 days ago", text(twoDays, at = earlyMorning + 20 * 3_600_000))
    }
}

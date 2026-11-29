package dev.kern.i18n

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35])
class RelativeTimeTest {

    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 11, 29, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun ago(minutes: Long) = now - minutes * 60_000
    private fun text(time: Long, locale: Locale = Locale.ENGLISH) = RelativeTime.format(time, now, locale, zone)

    @Test
    fun under_a_minute_reads_as_now() {
        assertEquals("Now", text(now - 30_000))
        assertEquals("Now", text(now))
    }

    @Test
    fun minutes_hours_and_days_are_counted_in_the_unit_that_fits() {
        assertEquals("1 minute ago", text(ago(1)))
        assertEquals("5 minutes ago", text(ago(5)))
        assertEquals("1 hour ago", text(ago(60)))
        assertEquals("3 hours ago", text(ago(3 * 60)))
        assertEquals("3 days ago", text(ago(3 * 24 * 60)))
    }

    @Test
    fun the_day_before_reads_as_yesterday() {
        assertEquals("Yesterday", text(ago(24 * 60 + 5)))
    }

    @Test
    fun a_week_or_more_ago_is_a_short_date_with_the_year_only_when_it_differs() {
        assertEquals("Nov 19", text(ago(10 * 24 * 60)))
        assertEquals("Nov 3, 2025", text(ZonedDateTime.of(2025, 11, 3, 9, 0, 0, 0, zone).toInstant().toEpochMilli()))
    }

    @Test
    fun a_time_ahead_reads_the_same_way_pointing_forward() {
        assertEquals("In 5 minutes", text(now + 5 * 60_000))
        assertEquals("Tomorrow", text(now + 25 * 3_600_000))
    }

    @Test
    fun the_words_follow_the_locale_given() {
        assertEquals("Vor 5 Minuten", text(ago(5), Locale.GERMAN))
        assertNotEquals(text(ago(5)), text(ago(5), Locale.forLanguageTag("ta")))
        assertNotEquals(text(ago(10 * 24 * 60)), text(ago(10 * 24 * 60), Locale.forLanguageTag("ja")))
    }

    @Test
    fun the_day_is_the_day_in_the_zone_given() {
        val lateEvening = ZonedDateTime.of(2026, 11, 28, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        val earlyMorning = ZonedDateTime.of(2026, 11, 29, 0, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("1 hour ago", RelativeTime.format(lateEvening, earlyMorning, Locale.ENGLISH, zone))
        val twoDays = ZonedDateTime.of(2026, 11, 27, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("2 days ago", RelativeTime.format(twoDays, earlyMorning + 20 * 3_600_000, Locale.ENGLISH, zone))
    }
}

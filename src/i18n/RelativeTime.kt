package dev.kern.i18n

import android.icu.text.DateFormat
import android.icu.text.DisplayContext
import android.icu.text.NumberFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.icu.util.TimeZone
import android.icu.util.ULocale
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * A time as people say it ("5 minutes ago", "Yesterday", "Nov 3"), worded in [Locale] given and not
 * in the language of the phone, which the platform's own relative time helper uses.
 */
object RelativeTime {

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS
    private const val WEEK_MS = 7 * DAY_MS
    private const val SKELETON_SAME_YEAR = "MMMd"
    private const val SKELETON_OTHER_YEAR = "yMMMd"

    /**
     * Text for [time] as seen at [now]. Under a minute away reads as "now", under an hour in minutes,
     * under a day in hours, under a week in days ("Yesterday" for one), and anything further away as
     * a short date, with the year only when it is not the year of [now]. Times after [now] read the
     * same way pointing forward.
     */
    fun format(time: Long, now: Long, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String {
        val uLocale = ULocale.forLocale(locale)
        val formatter = RelativeDateTimeFormatter.getInstance(
            uLocale,
            NumberFormat.getInstance(uLocale),
            RelativeDateTimeFormatter.Style.LONG,
            DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE,
        )
        val elapsed = now - time
        val direction = if (elapsed >= 0) Direction.LAST else Direction.NEXT
        val distance = abs(elapsed)
        return when {
            distance < MINUTE_MS -> formatter.format(Direction.PLAIN, AbsoluteUnit.NOW)
            distance < HOUR_MS -> formatter.format((distance / MINUTE_MS).toDouble(), direction, RelativeUnit.MINUTES)
            distance < DAY_MS -> formatter.format((distance / HOUR_MS).toDouble(), direction, RelativeUnit.HOURS)
            distance < WEEK_MS -> days(formatter, direction, calendarDays(time, now, zone))
            else -> date(time, now, uLocale, zone)
        }
    }

    private fun days(formatter: RelativeDateTimeFormatter, direction: Direction, count: Long): String =
        if (count == 1L) {
            formatter.format(direction, AbsoluteUnit.DAY)
        } else {
            formatter.format(count.toDouble(), direction, RelativeUnit.DAYS)
        }

    private fun calendarDays(time: Long, now: Long, zone: ZoneId): Long =
        abs(ChronoUnit.DAYS.between(dayOf(time, zone), dayOf(now, zone)))

    private fun dayOf(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun date(time: Long, now: Long, locale: ULocale, zone: ZoneId): String {
        val sameYear = dayOf(time, zone).year == dayOf(now, zone).year
        val format = DateFormat.getInstanceForSkeleton(if (sameYear) SKELETON_SAME_YEAR else SKELETON_OTHER_YEAR, locale)
        format.setContext(DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE)
        format.timeZone = TimeZone.getTimeZone(zone.id)
        return format.format(Date(time))
    }
}

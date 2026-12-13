package dev.kern.i18n

import android.content.res.Resources
import android.icu.text.DateFormat
import android.icu.text.DisplayContext
import android.icu.util.TimeZone
import android.icu.util.ULocale
import dev.kern.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * A time as people say it ("5 minutes ago", "Yesterday", "Nov 3"), worded in the app's language.
 *
 * The phrases are Kern's own strings, so every language the app is shown in has them. The
 * platform's date data words them for only some languages and gives symbols such as `-20 min`
 * for the rest. Month names come from the platform's date data; a language it has none for gets
 * an ISO 8601 date (2025-12-05) instead of the data's own fallback (`M12 5`).
 */
object RelativeTime {

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS
    private const val WEEK_MS = 7 * DAY_MS
    private const val SKELETON_SAME_YEAR = "MMMd"
    private const val SKELETON_OTHER_YEAR = "yMMMd"
    private val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val datedLanguages: Set<String> by lazy { ULocale.getAvailableLocales().mapTo(HashSet()) { it.language } }

    /**
     * Text for [time] as seen at [now], from [resources] in the app's language, with month names in
     * [locale]. Under a minute away reads as "now", under an hour in minutes, under a day in hours,
     * under a week in calendar days ("Yesterday" for one), and anything further away as a short
     * date, with the year only when it is not the year of [now]. Times after [now] read the same
     * way pointing forward.
     */
    fun format(
        time: Long,
        now: Long,
        resources: Resources,
        locale: Locale,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val ahead = time > now
        val distance = abs(now - time)
        return when {
            distance < MINUTE_MS -> resources.getString(R.string.time_now)
            distance < HOUR_MS -> count(
                resources, if (ahead) R.plurals.time_in_minutes else R.plurals.time_minutes_ago, distance / MINUTE_MS)
            distance < DAY_MS -> count(
                resources, if (ahead) R.plurals.time_in_hours else R.plurals.time_hours_ago, distance / HOUR_MS)
            distance < WEEK_MS -> days(resources, ahead, calendarDays(time, now, zone))
            else -> date(time, now, ULocale.forLocale(locale), zone)
        }
    }

    private fun count(resources: Resources, id: Int, n: Long): String =
        resources.getQuantityString(id, n.toInt(), n.toInt())

    private fun days(resources: Resources, ahead: Boolean, count: Long): String =
        if (count == 1L) {
            resources.getString(if (ahead) R.string.time_tomorrow else R.string.time_yesterday)
        } else {
            count(resources, if (ahead) R.plurals.time_in_days else R.plurals.time_days_ago, count)
        }

    private fun calendarDays(time: Long, now: Long, zone: ZoneId): Long =
        abs(ChronoUnit.DAYS.between(dayOf(time, zone), dayOf(now, zone)))

    private fun dayOf(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /**
     * A short date in [locale], or the ISO date when the platform has no date data for its language:
     * it would then borrow month names from the default locale or write them as `M12`.
     */
    private fun date(time: Long, now: Long, locale: ULocale, zone: ZoneId): String {
        if (locale.language !in datedLanguages) return ISO_DATE.format(dayOf(time, zone))
        val skeleton = if (dayOf(time, zone).year == dayOf(now, zone).year) SKELETON_SAME_YEAR else SKELETON_OTHER_YEAR
        return shortDate(skeleton, locale, time, zone)
    }

    private fun shortDate(skeleton: String, locale: ULocale, time: Long, zone: ZoneId): String {
        val format = DateFormat.getInstanceForSkeleton(skeleton, locale)
        format.setContext(DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE)
        format.timeZone = TimeZone.getTimeZone(zone.id)
        return format.format(Date(time))
    }
}

package com.xaarlox.keytlin.ui.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Dates in the UI: a fixed numeric format (dd.MM.yyyy, 24-hour time) instead of the system
 * locale one, so an English interface does not show "8 груд. 2026 р." on a Ukrainian phone.
 * Recent dates are relative: "Today", "Yesterday"
 */
object DateTimeText {

    private const val DATE_PATTERN = "dd.MM.yyyy"
    private const val TIME_PATTERN = "HH:mm"

    /** Full form for statuses: "Today, 14:30", "Yesterday, 09:05", "08.12.2026, 14:30" */
    fun full(
        millis: Long,
        now: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val time = format(TIME_PATTERN, millis, timeZone)
        return when (daysAgo(millis, now, timeZone)) {
            0 -> "Today, $time"
            1 -> "Yesterday, $time"
            else -> "${format(DATE_PATTERN, millis, timeZone)}, $time"
        }
    }

    /** Short form for lists: "14:30" today, "Yesterday", otherwise "08.12.2026" */
    fun compact(
        millis: Long,
        now: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = when (daysAgo(millis, now, timeZone)) {
        0 -> format(TIME_PATTERN, millis, timeZone)
        1 -> "Yesterday"
        else -> format(DATE_PATTERN, millis, timeZone)
    }

    /** Calendar days between the dates (not 24-hour periods): 23:59 → 00:01 is already 1 */
    private fun daysAgo(millis: Long, now: Long, timeZone: TimeZone): Int {
        val then = startOfDay(millis, timeZone)
        val today = startOfDay(now, timeZone)
        return when {
            then == today -> 0
            then == startOfDay(today - 1, timeZone) -> 1
            else -> 2 // older or in the future: show the date itself
        }
    }

    private fun startOfDay(millis: Long, timeZone: TimeZone): Long =
        Calendar.getInstance(timeZone).apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // Locale.ROOT: Western digits whatever the system language is
    private fun format(pattern: String, millis: Long, timeZone: TimeZone): String =
        SimpleDateFormat(pattern, Locale.ROOT).apply { this.timeZone = timeZone }
            .format(Date(millis))
}
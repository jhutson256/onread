package com.example.onread.util

import java.util.Calendar

/**
 * REMINDER HOURS ("Only remind me between...")
 *
 * The person picks a start and end time. A reminder that comes due outside
 * those hours waits until the next start time instead of buzzing right away.
 *
 * Examples with 9:00 AM - 9:00 PM:
 *   - due at 3:00 PM  -> shown at 3:00 PM
 *   - due at 11:30 PM -> held until 9:00 AM the next morning
 *   - due at 6:00 AM  -> held until 9:00 AM the same morning
 *
 * Overnight hours also work (for example 6:00 PM - 2:00 AM).
 * If start and end are the same time, reminders are never held.
 */
object ReminderHoursHelper {

    /**
     * Returns null if a reminder may be shown at [nowMs].
     * Otherwise returns the time (in milliseconds) it should wait until.
     */
    fun holdUntil(
        nowMs: Long,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Long? {
        val start = startHour * 60 + startMinute
        val end = endHour * 60 + endMinute
        if (start == end) return null

        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

        val insideHours = if (start < end) {
            nowMinutes in start until end
        } else {
            // Overnight, e.g. 18:00 - 02:00
            nowMinutes >= start || nowMinutes < end
        }
        if (insideHours) return null

        // Wait until the next start time (today if it's still ahead, otherwise tomorrow).
        val nextStart = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, startHour)
            set(Calendar.MINUTE, startMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (nextStart.timeInMillis <= nowMs) {
            nextStart.add(Calendar.DAY_OF_YEAR, 1)
        }
        return nextStart.timeInMillis
    }
}
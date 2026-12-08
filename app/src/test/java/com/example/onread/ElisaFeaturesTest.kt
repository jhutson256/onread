package com.example.onread

import com.example.onread.data.ReplySettings
import com.example.onread.data.ReplyStyle
import com.example.onread.data.ReplyStyles
import com.example.onread.util.NotificationHelper
import com.example.onread.util.ReminderHoursHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Automated tests for the snooze button, reminder hours
 * ("Only remind me during these hours") and reply styles (setting presets).
 *
 * Run them in Android Studio: right-click this file > Run.
 */
class ElisaFeaturesTest {

    // ---------- helpers ----------

    /** A time on Dec 7, 2026 (or another day), in milliseconds. */
    private fun at(hour: Int, minute: Int, day: Int = 7, month: Int = Calendar.DECEMBER): Long =
        Calendar.getInstance().apply {
            set(2026, month, day, hour, minute, 30)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** A time on the exact minute, for comparing "hold until" results. */
    private fun exactly(hour: Int, minute: Int, day: Int = 7, year: Int = 2026, month: Int = Calendar.DECEMBER): Long =
        Calendar.getInstance().apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** The settings a style would leave behind after being applied. */
    private fun settingsFor(style: ReplyStyle) = ReplySettings(
        delayMinutes = style.delayMinutes,
        useSpecificTime = style.useSpecificTime,
        specificHour = style.specificHour,
        specificMinute = style.specificMinute,
        snoozeEnabled = style.snoozeEnabled,
        snoozeDurationMinutes = style.snoozeDurationMinutes,
        maxSnoozeCount = style.maxSnoozeCount,
        savedContactsOnly = style.savedContactsOnly
    )

    // The same option lists as the sliders in SettingsScreen.
    private val delaySliderOptions = buildList {
        add(1); add(5)
        addAll((10..60 step 5).toList())
        addAll((90..720 step 30).toList())
        addAll((780..1440 step 60).toList())
    }
    private val snoozeSliderOptions = buildList {
        add(1); add(5)
        addAll((10..60 step 5).toList())
        addAll((90..240 step 30).toList())
    }

    // ---------- Snooze button ----------

    @Test
    fun snooze_buttonShowsMinutes() {
        assertEquals("Remind me in 15 min", NotificationHelper.snoozeActionLabel(15, 0, 3))
    }

    @Test
    fun snooze_buttonShowsHours() {
        assertEquals("Remind me in 1 hour", NotificationHelper.snoozeActionLabel(60, 0, 3))
        assertEquals("Remind me in 2 hours", NotificationHelper.snoozeActionLabel(120, 0, 3))
        assertEquals("Remind me in 1 hr 30 min", NotificationHelper.snoozeActionLabel(90, 0, 3))
    }

    @Test
    fun snooze_lastAllowedSnoozeSaysLastTime() {
        // "Snooze up to 3 times": snoozes 1 and 2 are normal, the 3rd is the last one
        assertFalse(NotificationHelper.snoozeActionLabel(15, 0, 3).contains("last time"))
        assertFalse(NotificationHelper.snoozeActionLabel(15, 1, 3).contains("last time"))
        assertEquals("Remind me in 15 min (last time)", NotificationHelper.snoozeActionLabel(15, 2, 3))
    }

    @Test
    fun snooze_onlyOneSnoozeAllowed_firstIsAlsoLast() {
        assertEquals("Remind me in 10 min (last time)", NotificationHelper.snoozeActionLabel(10, 0, 1))
    }

    @Test
    fun snooze_everySliderValueHasReadableText() {
        snoozeSliderOptions.forEach { minutes ->
            val text = NotificationHelper.formatSnoozeDuration(minutes)
            assertTrue("$minutes -> $text", text.isNotBlank())
            assertFalse("$minutes -> $text", text.contains("hr 0 min"))
        }
        assertEquals("4 hours", NotificationHelper.formatSnoozeDuration(240))
        assertEquals("2 hr 30 min", NotificationHelper.formatSnoozeDuration(150))
    }

    // ---------- Reminder hours (9:00 AM - 9:00 PM) ----------

    @Test
    fun reminderHours_insideHours_showsNow() {
        assertNull(ReminderHoursHelper.holdUntil(at(15, 0), 9, 0, 21, 0))
    }

    @Test
    fun reminderHours_lateNight_waitsUntilNextMorning() {
        assertEquals(
            exactly(9, 0, day = 8),
            ReminderHoursHelper.holdUntil(at(23, 30), 9, 0, 21, 0)
        )
    }

    @Test
    fun reminderHours_earlyMorning_waitsUntilSameMorning() {
        assertEquals(
            exactly(9, 0),
            ReminderHoursHelper.holdUntil(at(6, 0), 9, 0, 21, 0)
        )
    }

    @Test
    fun reminderHours_exactlyAtEndTime_waitsUntilNextMorning() {
        assertEquals(
            exactly(9, 0, day = 8),
            ReminderHoursHelper.holdUntil(at(21, 0), 9, 0, 21, 0)
        )
    }

    @Test
    fun reminderHours_overnightHours_afterMidnightShowsNow() {
        // 6:00 PM - 2:00 AM
        assertNull(ReminderHoursHelper.holdUntil(at(1, 0), 18, 0, 2, 0))
    }

    @Test
    fun reminderHours_overnightHours_middayWaitsUntilEvening() {
        assertEquals(
            exactly(18, 0),
            ReminderHoursHelper.holdUntil(at(10, 0), 18, 0, 2, 0)
        )
    }

    @Test
    fun reminderHours_exactlyAtStartTime_showsNow() {
        assertNull(ReminderHoursHelper.holdUntil(at(9, 0), 9, 0, 21, 0))
    }

    @Test
    fun reminderHours_hoursWithMinutes_work() {
        // 8:30 AM - 5:45 PM
        assertNull(ReminderHoursHelper.holdUntil(at(17, 44), 8, 30, 17, 45))
        assertEquals(exactly(8, 30, day = 8), ReminderHoursHelper.holdUntil(at(17, 45), 8, 30, 17, 45))
    }

    @Test
    fun reminderHours_newYearsEve_waitsUntilJanuaryFirst() {
        assertEquals(
            exactly(9, 0, day = 1, year = 2027, month = Calendar.JANUARY),
            ReminderHoursHelper.holdUntil(at(23, 30, day = 31), 9, 0, 21, 0)
        )
    }

    @Test
    fun reminderHours_sameStartAndEnd_neverHolds() {
        assertNull(ReminderHoursHelper.holdUntil(at(3, 0), 9, 0, 9, 0))
    }

    // ---------- Reply styles ----------

    @Test
    fun replyStyles_eachStyleIsRecognizedAfterApplying() {
        ReplyStyles.all.forEach { style ->
            assertEquals(style.name, style, ReplyStyles.matching(settingsFor(style)))
        }
    }

    @Test
    fun replyStyles_changingOneSetting_becomesCustom() {
        val tweaked = settingsFor(ReplyStyles.GENTLE_NUDGE).copy(snoozeDurationMinutes = 15)
        assertNull(ReplyStyles.matching(tweaked))
    }

    @Test
    fun replyStyles_clockStyleIgnoresTheDelaySlider() {
        val clock = settingsFor(ReplyStyles.END_OF_DAY).copy(delayMinutes = 45)
        assertEquals(ReplyStyles.END_OF_DAY, ReplyStyles.matching(clock))
    }

    @Test
    fun replyStyles_snoozeOffStyleIgnoresSnoozeSliders() {
        val noSnooze = settingsFor(ReplyStyles.ONLY_MY_PEOPLE)
            .copy(snoozeDurationMinutes = 90, maxSnoozeCount = 5)
        assertEquals(ReplyStyles.ONLY_MY_PEOPLE, ReplyStyles.matching(noSnooze))
    }

    @Test
    fun replyStyles_idsAreUniqueAndFindable() {
        val ids = ReplyStyles.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { assertNotNull(ReplyStyles.byId(it)) }
        assertNull(ReplyStyles.byId("not_a_style"))
    }

    @Test
    fun replyStyles_everyStyleHasNameDescriptionAndExample() {
        ReplyStyles.all.forEach { style ->
            assertTrue(style.id, style.name.isNotBlank())
            assertTrue(style.id, style.description.isNotBlank())
            assertTrue(style.id, style.example.isNotBlank())
        }
        val names = ReplyStyles.all.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun replyStyles_recommendedStyleIsInTheList() {
        assertTrue(ReplyStyles.all.contains(ReplyStyles.RECOMMENDED))
    }

    @Test
    fun replyStyles_valuesFitTheSettingsSliders() {
        ReplyStyles.all.forEach { style ->
            if (!style.useSpecificTime) {
                assertTrue("${style.name} delay", style.delayMinutes in delaySliderOptions)
            }
            if (style.snoozeEnabled) {
                assertTrue("${style.name} snooze", style.snoozeDurationMinutes in snoozeSliderOptions)
                assertTrue("${style.name} max snoozes", style.maxSnoozeCount in 1..5)
            }
        }
    }
}
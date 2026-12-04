package com.example.onread.util

import com.example.onread.data.entity.ContactSettingEntity
import com.example.onread.data.entity.GroupEntity
import java.util.Calendar

object ReminderSchedulingHelper {

    data class ResolvedSettings(
        val isReminderEnabled: Boolean,
        val triggerTime: Long
    )

    fun calculateTriggerTime(
        messageTimestamp: Long,
        delayMinutes: Int,
        useTimeframe: Boolean = false,
        startHour: Int = 9,
        startMinute: Int = 0,
        endHour: Int = 21,
        endMinute: Int = 0,
        activeDaysOfWeekStr: String = "MON,TUE,WED,THU,FRI,SAT,SUN"
    ): Long {
        val targetTime = messageTimestamp + (delayMinutes * 60 * 1000L)
        return adjustTargetTimeForTimeframeAndDays(
            targetTimeMs = targetTime,
            useTimeframe = useTimeframe,
            startHour = startHour,
            startMinute = startMinute,
            endHour = endHour,
            endMinute = endMinute,
            activeDaysOfWeekStr = activeDaysOfWeekStr
        )
    }

    fun calculateTriggerTime(
        timestampMs: Long,
        useSpecificTime: Boolean,
        specificHour: Int,
        specificMinute: Int,
        customDelayMinutes: Int?,
        defaultDelayMinutes: Int,
        useTimeframe: Boolean = false,
        startHour: Int = 9,
        startMinute: Int = 0,
        endHour: Int = 21,
        endMinute: Int = 0,
        activeDaysOfWeekStr: String = "MON,TUE,WED,THU,FRI,SAT,SUN"
    ): Long {
        val targetTime = if (useSpecificTime) {
            val calendar = Calendar.getInstance().apply {
                timeInMillis = timestampMs
                set(Calendar.HOUR_OF_DAY, specificHour)
                set(Calendar.MINUTE, specificMinute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (calendar.timeInMillis <= timestampMs) {
                calendar.add(Calendar.DAY_OF_YEAR, 1)
            }
            calendar.timeInMillis
        } else {
            val delay = customDelayMinutes ?: defaultDelayMinutes
            timestampMs + (delay * 60 * 1000L)
        }

        return adjustTargetTimeForTimeframeAndDays(
            targetTimeMs = targetTime,
            useTimeframe = useTimeframe,
            startHour = startHour,
            startMinute = startMinute,
            endHour = endHour,
            endMinute = endMinute,
            activeDaysOfWeekStr = activeDaysOfWeekStr
        )
    }

    private fun adjustTargetTimeForTimeframeAndDays(
        targetTimeMs: Long,
        useTimeframe: Boolean,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        activeDaysOfWeekStr: String
    ): Long {
        val activeDays = activeDaysOfWeekStr.split(",")
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val effectiveActiveDays = if (activeDays.isEmpty()) {
            setOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        } else {
            activeDays
        }

        fun getDayOfWeekStr(cal: Calendar): String {
            return when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SUNDAY -> "SUN"
                Calendar.MONDAY -> "MON"
                Calendar.TUESDAY -> "TUE"
                Calendar.WEDNESDAY -> "WED"
                Calendar.THURSDAY -> "THU"
                Calendar.FRIDAY -> "FRI"
                Calendar.SATURDAY -> "SAT"
                else -> ""
            }
        }

        val cal = Calendar.getInstance().apply {
            timeInMillis = targetTimeMs
        }

        val currentDayStr = getDayOfWeekStr(cal)
        val isDayActive = effectiveActiveDays.contains(currentDayStr)

        if (isDayActive) {
            if (!useTimeframe) {
                return cal.timeInMillis
            }

            val startCal = (cal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, startHour)
                set(Calendar.MINUTE, startMinute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val endCal = (cal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, endHour)
                set(Calendar.MINUTE, endMinute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            if (cal.timeInMillis < startCal.timeInMillis) {
                return startCal.timeInMillis
            } else if (cal.timeInMillis <= endCal.timeInMillis) {
                return cal.timeInMillis
            }
        }

        cal.add(Calendar.DAY_OF_YEAR, 1)
        while (!effectiveActiveDays.contains(getDayOfWeekStr(cal))) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        cal.set(Calendar.HOUR_OF_DAY, startHour)
        cal.set(Calendar.MINUTE, startMinute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        return cal.timeInMillis
    }

    fun resolveSettings(
        contact: ContactSettingEntity,
        group: GroupEntity?,
        defaultDelayMinutes: Int,
        timestampMs: Long,
        globalUseTimeframe: Boolean = false,
        globalTimeframeStartHour: Int = 9,
        globalTimeframeStartMinute: Int = 0,
        globalTimeframeEndHour: Int = 21,
        globalTimeframeEndMinute: Int = 0,
        globalActiveDaysOfWeek: String = "MON,TUE,WED,THU,FRI,SAT,SUN"
    ): ResolvedSettings {
        val hasGroup = group != null && contact.groupId == group.id

        val isEnabled = if (hasGroup) {
            group.isReminderEnabled
        } else {
            contact.isReminderEnabled
        }

        val useSpecific = if (hasGroup) {
            group.useSpecificTime
        } else {
            contact.useSpecificTime
        }

        val specificHour = if (hasGroup) {
            group.specificHour
        } else {
            contact.specificHour
        }

        val specificMinute = if (hasGroup) {
            group.specificMinute
        } else {
            contact.specificMinute
        }

        val delay = if (hasGroup) {
            group.customDelayMinutes
        } else {
            contact.customDelayMinutes
        }

        val (useTimeframe, startHour, startMinute, endHour, endMinute, activeDays) = when {
            hasGroup && group.useTimeframe -> {
                TimeframeConfig(group.useTimeframe, group.timeframeStartHour, group.timeframeStartMinute, group.timeframeEndHour, group.timeframeEndMinute, group.activeDaysOfWeek)
            }
            contact.useTimeframe -> {
                TimeframeConfig(contact.useTimeframe, contact.timeframeStartHour, contact.timeframeStartMinute, contact.timeframeEndHour, contact.timeframeEndMinute, contact.activeDaysOfWeek)
            }
            else -> {
                TimeframeConfig(globalUseTimeframe, globalTimeframeStartHour, globalTimeframeStartMinute, globalTimeframeEndHour, globalTimeframeEndMinute, globalActiveDaysOfWeek)
            }
        }

        val triggerTime = calculateTriggerTime(
            timestampMs = timestampMs,
            useSpecificTime = useSpecific,
            specificHour = specificHour,
            specificMinute = specificMinute,
            customDelayMinutes = delay,
            defaultDelayMinutes = defaultDelayMinutes,
            useTimeframe = useTimeframe,
            startHour = startHour,
            startMinute = startMinute,
            endHour = endHour,
            endMinute = endMinute,
            activeDaysOfWeekStr = activeDays
        )

        return ResolvedSettings(
            isReminderEnabled = isEnabled,
            triggerTime = triggerTime
        )
    }

    private data class TimeframeConfig(
        val useTimeframe: Boolean,
        val startHour: Int,
        val startMinute: Int,
        val endHour: Int,
        val endMinute: Int,
        val activeDays: String
    )
}

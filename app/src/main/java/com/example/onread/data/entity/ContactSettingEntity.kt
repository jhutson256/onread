package com.example.onread.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contact_settings")
data class ContactSettingEntity(
    @PrimaryKey
    val contactId: String,
    val phoneNumber: String,
    val displayName: String,
    val isReminderEnabled: Boolean = true,
    val customDelayMinutes: Int? = null,
    val useSpecificTime: Boolean = false,
    val specificHour: Int = 9,
    val specificMinute: Int = 0,
    val groupId: String? = null,
    val customDelayUpdatedAt: Long = 0L,
    val groupAssignedAt: Long = 0L,
    val isSavedContact: Boolean = true,
    val useTimeframe: Boolean = false,
    val timeframeStartHour: Int = 9,
    val timeframeStartMinute: Int = 0,
    val timeframeEndHour: Int = 21,
    val timeframeEndMinute: Int = 0,
    val activeDaysOfWeek: String = "MON,TUE,WED,THU,FRI,SAT,SUN"
)

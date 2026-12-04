package com.example.onread.data.repository

import android.content.Context
import com.example.onread.data.ReplySettings
import com.example.onread.data.ReplyStyle
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings_preferences")

class SettingsRepository(private val context: Context) {

    private object PreferencesKeys {
        val COLOR_THEME = stringPreferencesKey("color_theme")
        val DEFAULT_DELAY_MINUTES = intPreferencesKey("default_delay_minutes")
        val SAVED_CONTACTS_ONLY = booleanPreferencesKey("saved_contacts_only")
        val USE_SPECIFIC_TIME = booleanPreferencesKey("use_specific_time")
        val SPECIFIC_TIME_HOUR = intPreferencesKey("specific_time_hour")
        val SPECIFIC_TIME_MINUTE = intPreferencesKey("specific_time_minute")
        val HAS_SEEN_ONBOARDING = booleanPreferencesKey("has_seen_onboarding")
        val DEFAULT_CONTACT_REMINDER_ENABLED = booleanPreferencesKey("default_contact_reminder_enabled")
        val SNOOZE_ENABLED = booleanPreferencesKey("snooze_enabled")
        val SNOOZE_DURATION_MINUTES = intPreferencesKey("default_snooze_duration_minutes")
        val MAX_SNOOZE_COUNT = intPreferencesKey("max_snooze_count")
        val LAST_REPLY_STYLE = stringPreferencesKey("last_reply_style")
        val USE_REMINDER_HOURS = booleanPreferencesKey("use_reminder_hours")
        val REMINDER_HOURS_START_HOUR = intPreferencesKey("reminder_hours_start_hour")
        val REMINDER_HOURS_START_MINUTE = intPreferencesKey("reminder_hours_start_minute")
        val REMINDER_HOURS_END_HOUR = intPreferencesKey("reminder_hours_end_hour")
        val REMINDER_HOURS_END_MINUTE = intPreferencesKey("reminder_hours_end_minute")
    }

    val colorThemeFlow: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.COLOR_THEME] ?: "SYSTEM"
        }

    val defaultDelayMinutesFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.DEFAULT_DELAY_MINUTES] ?: 30
        }

    val savedContactsOnlyFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SAVED_CONTACTS_ONLY] ?: false
        }

    val useSpecificTimeFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_SPECIFIC_TIME] ?: false
        }

    val specificTimeHourFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SPECIFIC_TIME_HOUR] ?: 18 // Default 6:30 PM (18:30)
        }

    val specificTimeMinuteFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SPECIFIC_TIME_MINUTE] ?: 30
        }
    val hasSeenOnboarding: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HAS_SEEN_ONBOARDING] ?: false
        }

    val defaultContactReminderEnabled: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.DEFAULT_CONTACT_REMINDER_ENABLED] ?: true
        }

    val snoozeEnabledFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SNOOZE_ENABLED] ?: true
        }

    val snoozeDurationMinutesFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SNOOZE_DURATION_MINUTES] ?: 15
        }

    val maxSnoozeCountFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.MAX_SNOOZE_COUNT] ?: 3
        }

    // ===== Reminder hours (only remind me between...) =====
    // Off by default. Default hours: 9:00 AM to 9:00 PM.

    val useReminderHoursFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_REMINDER_HOURS] ?: false
        }

    val reminderHoursStartHourFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.REMINDER_HOURS_START_HOUR] ?: 9
        }

    val reminderHoursStartMinuteFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.REMINDER_HOURS_START_MINUTE] ?: 0
        }

    val reminderHoursEndHourFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.REMINDER_HOURS_END_HOUR] ?: 21
        }

    val reminderHoursEndMinuteFlow: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.REMINDER_HOURS_END_MINUTE] ?: 0
        }

    suspend fun updateUseReminderHours(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_REMINDER_HOURS] = enabled
        }
    }

    suspend fun updateReminderHoursStart(hour: Int, minute: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.REMINDER_HOURS_START_HOUR] = hour
            preferences[PreferencesKeys.REMINDER_HOURS_START_MINUTE] = minute
        }
    }

    suspend fun updateReminderHoursEnd(hour: Int, minute: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.REMINDER_HOURS_END_HOUR] = hour
            preferences[PreferencesKeys.REMINDER_HOURS_END_MINUTE] = minute
        }
    }

    // ===== Reply styles (setting presets) =====

    /** The id of the reply style the person picked most recently, or null if never. */
    val lastReplyStyleIdFlow: Flow<String?> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.LAST_REPLY_STYLE]
        }

    /** All the settings a reply style controls, read together (same defaults as above). */
    val replySettingsFlow: Flow<ReplySettings> = context.dataStore.data
        .map { preferences ->
            ReplySettings(
                delayMinutes = preferences[PreferencesKeys.DEFAULT_DELAY_MINUTES] ?: 30,
                useSpecificTime = preferences[PreferencesKeys.USE_SPECIFIC_TIME] ?: false,
                specificHour = preferences[PreferencesKeys.SPECIFIC_TIME_HOUR] ?: 18,
                specificMinute = preferences[PreferencesKeys.SPECIFIC_TIME_MINUTE] ?: 30,
                snoozeEnabled = preferences[PreferencesKeys.SNOOZE_ENABLED] ?: true,
                snoozeDurationMinutes = preferences[PreferencesKeys.SNOOZE_DURATION_MINUTES] ?: 15,
                maxSnoozeCount = preferences[PreferencesKeys.MAX_SNOOZE_COUNT] ?: 3,
                savedContactsOnly = preferences[PreferencesKeys.SAVED_CONTACTS_ONLY] ?: false
            )
        }

    /**
     * Saves all of a reply style's settings at once.
     * Settings the style doesn't use (like the delay in a clock-time style)
     * are left as they are.
     */
    suspend fun applyReplyStyle(style: ReplyStyle) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_SPECIFIC_TIME] = style.useSpecificTime
            if (style.useSpecificTime) {
                preferences[PreferencesKeys.SPECIFIC_TIME_HOUR] = style.specificHour
                preferences[PreferencesKeys.SPECIFIC_TIME_MINUTE] = style.specificMinute
            } else {
                preferences[PreferencesKeys.DEFAULT_DELAY_MINUTES] = style.delayMinutes
            }
            preferences[PreferencesKeys.SNOOZE_ENABLED] = style.snoozeEnabled
            if (style.snoozeEnabled) {
                preferences[PreferencesKeys.SNOOZE_DURATION_MINUTES] = style.snoozeDurationMinutes
                preferences[PreferencesKeys.MAX_SNOOZE_COUNT] = style.maxSnoozeCount
            }
            preferences[PreferencesKeys.SAVED_CONTACTS_ONLY] = style.savedContactsOnly
            preferences[PreferencesKeys.LAST_REPLY_STYLE] = style.id
        }
    }

    suspend fun setOnboardingCompleted(enableReminders: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HAS_SEEN_ONBOARDING] = true
            preferences[PreferencesKeys.DEFAULT_CONTACT_REMINDER_ENABLED] = enableReminders
        }
    }

    suspend fun updateColorTheme(theme: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLOR_THEME] = theme
        }
    }

    suspend fun updateDefaultDelayMinutes(minutes: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DEFAULT_DELAY_MINUTES] = minutes
        }
    }

    suspend fun updateSavedContactsOnly(savedOnly: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SAVED_CONTACTS_ONLY] = savedOnly
        }
    }

    suspend fun updateUseSpecificTime(useSpecific: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_SPECIFIC_TIME] = useSpecific
        }
    }

    suspend fun updateSpecificTime(hour: Int, minute: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SPECIFIC_TIME_HOUR] = hour
            preferences[PreferencesKeys.SPECIFIC_TIME_MINUTE] = minute
        }
    }
    suspend fun updateDefaultContactReminderEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DEFAULT_CONTACT_REMINDER_ENABLED] = enabled
        }
    }

    suspend fun updateSnoozeEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SNOOZE_ENABLED] = enabled
        }
    }

    suspend fun updateSnoozeDurationMinutes(minutes: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SNOOZE_DURATION_MINUTES] = minutes
        }
    }

    suspend fun updateMaxSnoozeCount(count: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MAX_SNOOZE_COUNT] = count
        }
    }
}
package com.example.onread.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.onread.data.ReplySettings
import com.example.onread.data.ReplyStyle
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.repository.ContactRepository
import com.example.onread.data.repository.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepository = SettingsRepository(application)
    private val contactRepository = ContactRepository(AppDatabase.getDatabase(application).contactDao())

    val colorTheme: StateFlow<String> = settingsRepository.colorThemeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "SYSTEM")

    val defaultDelayMinutes: StateFlow<Int> = settingsRepository.defaultDelayMinutesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 30)

    val savedContactsOnly: StateFlow<Boolean> = settingsRepository.savedContactsOnlyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val snoozeEnabled: StateFlow<Boolean> = settingsRepository.snoozeEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val snoozeDurationMinutes: StateFlow<Int> = settingsRepository.snoozeDurationMinutesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 15)

    val maxSnoozeCount: StateFlow<Int> = settingsRepository.maxSnoozeCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 3)

    val useSpecificTime: StateFlow<Boolean> = settingsRepository.useSpecificTimeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val specificTimeHour: StateFlow<Int> = settingsRepository.specificTimeHourFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 18)

    val specificTimeMinute: StateFlow<Int> = settingsRepository.specificTimeMinuteFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 30)

    // ===== Reminder hours (only remind me between...) =====
    val useReminderHours: StateFlow<Boolean> = settingsRepository.useReminderHoursFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val reminderHoursStartHour: StateFlow<Int> = settingsRepository.reminderHoursStartHourFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 9)

    val reminderHoursStartMinute: StateFlow<Int> = settingsRepository.reminderHoursStartMinuteFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val reminderHoursEndHour: StateFlow<Int> = settingsRepository.reminderHoursEndHourFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 21)

    val reminderHoursEndMinute: StateFlow<Int> = settingsRepository.reminderHoursEndMinuteFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    fun updateUseReminderHours(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateUseReminderHours(enabled) }
    }

    fun updateReminderHoursStart(hour: Int, minute: Int) {
        viewModelScope.launch { settingsRepository.updateReminderHoursStart(hour, minute) }
    }

    fun updateReminderHoursEnd(hour: Int, minute: Int) {
        viewModelScope.launch { settingsRepository.updateReminderHoursEnd(hour, minute) }
    }

    // ===== Reply styles (setting presets) =====
    val replySettings: StateFlow<ReplySettings?> = settingsRepository.replySettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val lastReplyStyleId: StateFlow<String?> = settingsRepository.lastReplyStyleIdFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun applyReplyStyle(style: ReplyStyle) {
        viewModelScope.launch {
            settingsRepository.applyReplyStyle(style)
            // Same rule as turning on "same time each day" by hand.
            if (style.useSpecificTime) {
                contactRepository.clearCustomDelaysForClockMode()
            }
        }
    }

    fun updateColorTheme(theme: String) {
        viewModelScope.launch {
            settingsRepository.updateColorTheme(theme)
        }
    }

    fun updateDefaultDelayMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsRepository.updateDefaultDelayMinutes(minutes)
        }
    }

    fun updateSavedContactsOnly(savedOnly: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSavedContactsOnly(savedOnly)
        }
    }

    fun updateSnoozeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSnoozeEnabled(enabled)
        }
    }

    fun updateSnoozeDurationMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsRepository.updateSnoozeDurationMinutes(minutes)
        }
    }

    fun updateMaxSnoozeCount(count: Int) {
        viewModelScope.launch {
            settingsRepository.updateMaxSnoozeCount(count)
        }
    }

    fun updateUseSpecificTime(useSpecific: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateUseSpecificTime(useSpecific)
            if (useSpecific) {
                contactRepository.clearCustomDelaysForClockMode()
            }
        }
    }

    fun updateSpecificTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            settingsRepository.updateSpecificTime(hour, minute)
        }
    }
}
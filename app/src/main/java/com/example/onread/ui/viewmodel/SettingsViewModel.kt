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

    val useTimeframe: StateFlow<Boolean> = settingsRepository.useTimeframeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val timeframeStartHour: StateFlow<Int> = settingsRepository.timeframeStartHourFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 9)

    val timeframeStartMinute: StateFlow<Int> = settingsRepository.timeframeStartMinuteFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val timeframeEndHour: StateFlow<Int> = settingsRepository.timeframeEndHourFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 21)

    val timeframeEndMinute: StateFlow<Int> = settingsRepository.timeframeEndMinuteFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val activeDaysOfWeek: StateFlow<String> = settingsRepository.activeDaysOfWeekFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "MON,TUE,WED,THU,FRI,SAT,SUN")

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

    fun updateUseTimeframe(useTimeframe: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateUseTimeframe(useTimeframe)
        }
    }

    fun updateTimeframeStart(hour: Int, minute: Int) {
        viewModelScope.launch {
            settingsRepository.updateTimeframeStart(hour, minute)
        }
    }

    fun updateTimeframeEnd(hour: Int, minute: Int) {
        viewModelScope.launch {
            settingsRepository.updateTimeframeEnd(hour, minute)
        }
    }

    fun updateActiveDaysOfWeek(daysStr: String) {
        viewModelScope.launch {
            settingsRepository.updateActiveDaysOfWeek(daysStr)
        }
    }
}

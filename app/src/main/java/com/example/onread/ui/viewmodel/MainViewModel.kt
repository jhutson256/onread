package com.example.onread.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.onread.data.ReplyStyle
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.repository.ContactRepository
import com.example.onread.data.repository.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Used by MainScreen for the first-launch tutorial only.
 * Each tab has its own view model (DashboardViewModel, ContactsViewModel,
 * GroupsViewModel, SettingsViewModel), so tab features belong there.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val contactRepository = ContactRepository(database.contactDao())
    private val settingsRepository = SettingsRepository(application)

    val hasSeenOnboarding: StateFlow<Boolean?> = settingsRepository.hasSeenOnboarding
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setOnboardingCompleted(enableReminders: Boolean, replyStyle: ReplyStyle? = null) {
        viewModelScope.launch {
            // Apply the reply style picked in the tutorial (null = "I'll set it up myself").
            if (replyStyle != null) {
                settingsRepository.applyReplyStyle(replyStyle)
                if (replyStyle.useSpecificTime) {
                    contactRepository.clearCustomDelaysForClockMode()
                }
            }
            settingsRepository.setOnboardingCompleted(enableReminders)
            contactRepository.updateAllReminderSettings(enableReminders)
        }
    }
}
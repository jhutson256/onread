package com.example.onread.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.entity.ContactSettingEntity
import com.example.onread.data.entity.GroupEntity
import com.example.onread.data.repository.ContactRepository
import com.example.onread.data.repository.GroupRepository
import com.example.onread.data.repository.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GroupsViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val groupRepository = GroupRepository(database.groupDao(), database.contactDao())
    private val contactRepository = ContactRepository(database.contactDao())

    val groups: StateFlow<List<GroupEntity>> = groupRepository.allGroups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val contacts: StateFlow<List<ContactSettingEntity>> = contactRepository.allContactSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val defaultDelayMinutes: StateFlow<Int> = SettingsRepository(application).defaultDelayMinutesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 30)

    fun insertOrUpdateGroup(group: GroupEntity) {
        viewModelScope.launch {
            groupRepository.insertOrUpdateGroup(group)
        }
    }

    fun updateGroup(group: GroupEntity) {
        viewModelScope.launch {
            groupRepository.updateGroup(group)
        }
    }

    fun deleteGroup(group: GroupEntity) {
        viewModelScope.launch {
            val contactList = contactRepository.allContactSettings.first()
            for (contact in contactList) {
                if (contact.groupId == group.id) {
                    database.contactDao().removeGroupFromContacts(group.id)
                }
            }
            groupRepository.deleteGroup(group)
        }
    }

    fun assignContactToGroup(contactId: String, groupId: String?) {
        viewModelScope.launch {
            val contact = contactRepository.getContactSettingById(contactId).first()
            if (contact != null) {
                if (groupId != null) {
                    val group = groupRepository.getGroupById(groupId).first()
                    if (group != null) {
                        database.contactDao().assignContactToGroupWithSettings(
                            contactId = contactId,
                            groupId = group.id,
                            isReminderEnabled = group.isReminderEnabled,
                            customDelayMinutes = group.customDelayMinutes,
                            useSpecificTime = group.useSpecificTime,
                            specificHour = group.specificHour,
                            specificMinute = group.specificMinute,
                            useTimeframe = group.useTimeframe,
                            timeframeStartHour = group.timeframeStartHour,
                            timeframeStartMinute = group.timeframeStartMinute,
                            timeframeEndHour = group.timeframeEndHour,
                            timeframeEndMinute = group.timeframeEndMinute,
                            activeDaysOfWeek = group.activeDaysOfWeek
                        )
                    } else {
                        database.contactDao().assignContactToGroupWithSettings(
                            contactId = contactId,
                            groupId = null,
                            isReminderEnabled = contact.isReminderEnabled,
                            customDelayMinutes = contact.customDelayMinutes,
                            useSpecificTime = contact.useSpecificTime,
                            specificHour = contact.specificHour,
                            specificMinute = contact.specificMinute,
                            useTimeframe = contact.useTimeframe,
                            timeframeStartHour = contact.timeframeStartHour,
                            timeframeStartMinute = contact.timeframeStartMinute,
                            timeframeEndHour = contact.timeframeEndHour,
                            timeframeEndMinute = contact.timeframeEndMinute,
                            activeDaysOfWeek = contact.activeDaysOfWeek
                        )
                    }
                } else {
                    database.contactDao().assignContactToGroupWithSettings(
                        contactId = contactId,
                        groupId = null,
                        isReminderEnabled = contact.isReminderEnabled,
                        customDelayMinutes = contact.customDelayMinutes,
                        useSpecificTime = contact.useSpecificTime,
                        specificHour = contact.specificHour,
                        specificMinute = contact.specificMinute,
                        useTimeframe = contact.useTimeframe,
                        timeframeStartHour = contact.timeframeStartHour,
                        timeframeStartMinute = contact.timeframeStartMinute,
                        timeframeEndHour = contact.timeframeEndHour,
                        timeframeEndMinute = contact.timeframeEndMinute,
                        activeDaysOfWeek = contact.activeDaysOfWeek
                    )
                }
            }
        }
    }
}

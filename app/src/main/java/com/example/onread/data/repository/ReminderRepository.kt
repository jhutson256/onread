package com.example.onread.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.onread.data.dao.ReminderDao
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.entity.ReminderEntity
import com.example.onread.observer.SmsContentObserver
import com.example.onread.service.RcsNotificationListenerService
import com.example.onread.util.ContactSyncHelper
import com.example.onread.util.MessageDeduplicator
import com.example.onread.util.NotificationHelper
import com.example.onread.util.ReminderSchedulingHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class MessageDirection {
    INCOMING,
    OUTGOING_REPLY
}

class ReminderRepository(private val reminderDao: ReminderDao) {

    private val insertionMutex = Mutex()

    val allReminders: Flow<List<ReminderEntity>> =
        reminderDao.getAllReminders()

    fun getPendingReminders(): Flow<List<ReminderEntity>> {
        return reminderDao.getPendingReminders()
    }

    fun getHistoryReminders(): Flow<List<ReminderEntity>> {
        return reminderDao.getHistoryReminders()
    }

    fun getReminderById(id: Long): Flow<ReminderEntity?> {
        return reminderDao.getReminderById(id)
    }

    fun getRemindersByStatus(
        status: String
    ): Flow<List<ReminderEntity>> {
        return reminderDao.getRemindersByStatus(status)
    }

    suspend fun handleIncomingAndReplyText(
        senderOrThreadId: String,
        direction: MessageDirection,
        timestamp: Long = System.currentTimeMillis(),
        context: Context? = null,
        messageBody: String = ""
    ) {
        val inputStr = senderOrThreadId.trim()
        if (inputStr.isBlank()) return

        if (direction == MessageDirection.INCOMING) {
            if (MessageDeduplicator.isDuplicateMessage(inputStr, messageBody, timestamp)) {
                Log.d("ONREAD_DEDUP", "DROPPED DUPLICATE INCOMING: $inputStr")
                return
            }

            var contactName = inputStr
            var phoneNumber = inputStr
            var triggerTime = timestamp + (30 * 60 * 1000L)
            val threadId = inputStr.toLongOrNull() ?: 0L

            if (context != null) {
                try {
                    val database = AppDatabase.getDatabase(context)
                    val contactDao = database.contactDao()
                    val groupDao = database.groupDao()
                    val settingsRepository = SettingsRepository(context)

                    val savedContactsOnly = settingsRepository.savedContactsOnlyFlow.first()
                    val defaultDelay = settingsRepository.defaultDelayMinutesFlow.first()
                    val defaultContactReminderEnabled = settingsRepository.defaultContactReminderEnabled.first()

                    val allContacts = contactDao.getAllContactSettings().first()
                    val contactSetting = RcsNotificationListenerService.resolveContactSetting(
                        context = context,
                        rawTitle = inputStr,
                        allContacts = allContacts,
                        savedContactsOnly = savedContactsOnly,
                        defaultContactReminderEnabled = defaultContactReminderEnabled
                    )

                    if (contactSetting == null) {

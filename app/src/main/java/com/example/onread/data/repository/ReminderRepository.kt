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
                        Log.d("ONREAD_CONSISTENCY", "Skipping INCOMING from $inputStr: contact rejected or null")
                        return
                    }

                    if (allContacts.none { it.contactId == contactSetting.contactId }) {
                        contactDao.insertContactSetting(contactSetting)
                    }

                    phoneNumber = contactSetting.phoneNumber
                    contactName = contactSetting.displayName

                    if (MessageDeduplicator.isDuplicateMessage(phoneNumber, messageBody, timestamp)) {
                        Log.d("ONREAD_DEDUP", "DROPPED DUPLICATE INCOMING for resolved number: $phoneNumber")
                        return
                    }

                    val groups = groupDao.getAllGroups().first()
                    val group = groups.find { it.id == contactSetting.groupId }

                    val globalUseTimeframe = settingsRepository.useTimeframeFlow.first()
                    val globalTimeframeStartHour = settingsRepository.timeframeStartHourFlow.first()
                    val globalTimeframeStartMinute = settingsRepository.timeframeStartMinuteFlow.first()
                    val globalTimeframeEndHour = settingsRepository.timeframeEndHourFlow.first()
                    val globalTimeframeEndMinute = settingsRepository.timeframeEndMinuteFlow.first()
                    val globalActiveDaysOfWeek = settingsRepository.activeDaysOfWeekFlow.first()

                    val resolved = ReminderSchedulingHelper.resolveSettings(
                        contact = contactSetting,
                        group = group,
                        defaultDelayMinutes = defaultDelay,
                        timestampMs = timestamp,
                        globalUseTimeframe = globalUseTimeframe,
                        globalTimeframeStartHour = globalTimeframeStartHour,
                        globalTimeframeStartMinute = globalTimeframeStartMinute,
                        globalTimeframeEndHour = globalTimeframeEndHour,
                        globalTimeframeEndMinute = globalTimeframeEndMinute,
                        globalActiveDaysOfWeek = globalActiveDaysOfWeek
                    )

                    if (!resolved.isReminderEnabled) {
                        Log.d("ONREAD_CONSISTENCY", "Skipping INCOMING from $phoneNumber: reminders disabled")
                        return
                    }

                    triggerTime = resolved.triggerTime
                } catch (e: Exception) {
                    Log.e("ReminderRepository", "Error resolving contact settings in INCOMING: $inputStr", e)
                }
            }

            val finalMessageBody = if (messageBody.isNotBlank()) messageBody else "[Text message]"
            val reminder = ReminderEntity(
                phoneNumber = phoneNumber,
                contactName = contactName,
                messageBody = finalMessageBody,
                timestamp = timestamp,
                triggerTime = triggerTime,
                status = "PENDING",
                threadId = threadId
            )

            val reminderId = insertReminder(reminder, skipDeduplication = true)
            if (reminderId <= 0L) {
                Log.d("ONREAD_CONSISTENCY", "Skipping duplicate INCOMING reminder in DB for $phoneNumber")
                return
            }

            Log.d("ONREAD_CONSISTENCY", "Inserted INCOMING ReminderEntity ID $reminderId for $contactName ($phoneNumber), triggerTime: $triggerTime")

            if (context != null) {
                NotificationHelper.scheduleReminderAlarm(context, reminderId, triggerTime)
            }
        } else if (direction == MessageDirection.OUTGOING_REPLY) {
            val inputThreadId = inputStr.toLongOrNull() ?: 0L
            val pendingReminders = reminderDao.getPendingRemindersList()

            for (pendingReminder in pendingReminders) {
                val phoneMatch = isPhoneNumberMatch(pendingReminder.phoneNumber, inputStr)
                val nameMatch = pendingReminder.contactName.trim().isNotBlank() &&
                        pendingReminder.contactName.trim().equals(inputStr, ignoreCase = true)
                val threadMatch = pendingReminder.threadId > 0L &&
                        (pendingReminder.threadId == inputThreadId || pendingReminder.threadId.toString() == inputStr)

                val isMatch = phoneMatch || nameMatch || threadMatch
                val isTimely = pendingReminder.timestamp <= timestamp + 10_000L

                if (isMatch && isTimely) {
                    reminderDao.updateStatus(pendingReminder.id, "DISMISSED")
                    if (context != null) {
                        NotificationHelper.cancelReminderAlarm(context, pendingReminder.id)
                        try {
                            NotificationManagerCompat.from(context).cancel(pendingReminder.id.toInt())
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    suspend fun insertReminder(reminder: ReminderEntity, skipDeduplication: Boolean = false): Long = insertionMutex.withLock {
        val isDuplicate = if (!skipDeduplication) {
            MessageDeduplicator.isDuplicateMessage(
                reminder.phoneNumber,
                reminder.messageBody,
                reminder.timestamp
            )
        } else {
            false
        }

        val phoneSuffix = reminder.phoneNumber.takeLast(10)
        val cutoffTime = reminder.timestamp - 30_000L

        val isDbDuplicate = reminderDao.hasRecentPendingReminder(
            phoneNumber = reminder.phoneNumber,
            phoneSuffix = phoneSuffix,
            messageBody = reminder.messageBody,
            cutoffTime = cutoffTime
        )

        if (isDuplicate || isDbDuplicate) {
            try {
                Log.d(
                    "ONREAD_DEDUP",
                    "DROPPED DUPLICATE: ${reminder.phoneNumber}"
                )
            } catch (_: Throwable) {
            }

            return@withLock -1L
        }

        val id = reminderDao.insertReminder(reminder)

        try {
            Log.d(
                "ONREAD_CONSISTENCY",
                "insertReminder succeeded: " +
                    "id=$id, " +
                    "phone=${reminder.phoneNumber}, " +
                    "name=${reminder.contactName}, " +
                    "threadId=${reminder.threadId}"
            )
        } catch (_: Throwable) {
        }

        return@withLock id
    }

    suspend fun isDuplicateReminder(
        phoneNumber: String,
        messageBody: String,
        timestamp: Long
    ): Boolean {
        if (
            MessageDeduplicator.isDuplicateMessage(
                phoneNumber,
                messageBody,
                timestamp
            )
        ) {
            return true
        }

        val cutoffTime = timestamp - 30_000L
        val phoneSuffix = phoneNumber.takeLast(10)

        return reminderDao.hasRecentPendingReminder(
            phoneNumber = phoneNumber,
            phoneSuffix = phoneSuffix,
            messageBody = messageBody,
            cutoffTime = cutoffTime
        )
    }

    suspend fun onUserRepliedToText(
        phoneNumber: String,
        threadId: Long = 0L,
        replyTimestamp: Long = System.currentTimeMillis(),
        context: Context? = null
    ) {
        val replyAddress = phoneNumber.trim()
        if (replyAddress.isNotBlank()) {
            handleIncomingAndReplyText(
                senderOrThreadId = replyAddress,
                direction = MessageDirection.OUTGOING_REPLY,
                timestamp = replyTimestamp,
                context = context
            )
        }
        if (threadId > 0L) {
            handleIncomingAndReplyText(
                senderOrThreadId = threadId.toString(),
                direction = MessageDirection.OUTGOING_REPLY,
                timestamp = replyTimestamp,
                context = context
            )
        }
    }

    suspend fun dismissReminder(reminderId: Long, context: Context? = null) {
        val reminder = reminderDao.getReminderById(reminderId).first() ?: return
        if (reminder.status != "DISMISSED") {
            reminderDao.updateReminder(reminder.copy(status = "DISMISSED"))
        }
        if (context != null) {
            NotificationHelper.cancelReminderAlarm(context, reminderId)
            try {
                NotificationManagerCompat.from(context).cancel(reminderId.toInt())
            } catch (_: Exception) {
            }
        }
    }

    suspend fun dismissPendingRemindersForNumber(phoneNumber: String) {
        handleIncomingAndReplyText(
            senderOrThreadId = phoneNumber,
            direction = MessageDirection.OUTGOING_REPLY,
            timestamp = System.currentTimeMillis(),
            context = null
        )
    }

    suspend fun dismissPendingRemindersForNumber(context: Context?, phoneNumber: String) {
        handleIncomingAndReplyText(
            senderOrThreadId = phoneNumber,
            direction = MessageDirection.OUTGOING_REPLY,
            timestamp = System.currentTimeMillis(),
            context = context
        )
    }

    companion object {
        fun isPhoneNumberMatch(num1: String, num2: String): Boolean {
            if (num1.equals(num2, ignoreCase = true)) return true
            val digits1 = num1.filter { it.isDigit() }
            val digits2 = num2.filter { it.isDigit() }
            if (digits1.isEmpty() || digits2.isEmpty()) {
                return num1.equals(num2, ignoreCase = true)
            }
            if (digits1 == digits2) return true
            val suffix1_10 = if (digits1.length >= 10) digits1.takeLast(10) else digits1
            val suffix2_10 = if (digits2.length >= 10) digits2.takeLast(10) else digits2
            if (suffix1_10.length >= 10 && suffix2_10.length >= 10 && suffix1_10 == suffix2_10) return true

            val suffix1 = if (digits1.length >= 7) digits1.takeLast(7) else digits1
            val suffix2 = if (digits2.length >= 7) digits2.takeLast(7) else digits2
            if (suffix1.length >= 7 && suffix2.length >= 7 && suffix1 == suffix2) return true
            if (digits1.length >= 7 && digits2.length >= 7 && (digits1.endsWith(digits2) || digits2.endsWith(digits1))) return true
            return false
        }
        Log.d(
            "ONREAD_CONSISTENCY",
            "Dismissed reminder ID ${matched.id} for outgoing response; " +
                "threadId=$threadId, phone=$phoneNumber, sourceMessageId=${matched.sourceMessageId}"
        )
    }

    suspend fun updateReminder(
        reminder: ReminderEntity
    ) {
        val previous = reminderDao.getReminderById(reminder.id).first()
        reminderDao.updateReminder(reminder)
        if (previous?.status != reminder.status) {
            Log.d(
                "ONREAD_CONSISTENCY",
                "Reminder ID ${reminder.id} status changed ${previous?.status} -> ${reminder.status}; " +
                    "reason=repository update"
            )
        }
    }

    suspend fun deleteReminder(
        reminder: ReminderEntity
    ) {
        reminderDao.deleteReminder(reminder)
    }

    suspend fun deleteReminderById(
        id: Long
    ) {
        reminderDao.deleteReminderById(id)
    }

    suspend fun checkAndDismissOutgoingResponses(context: Context?) {
        if (context == null) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        try {
            val pendingReminders = reminderDao.getPendingRemindersList()
            if (pendingReminders.isEmpty()) return

            val minTimestamp = pendingReminders.minOfOrNull { it.timestamp } ?: return

            val smsUri = Uri.parse("content://sms")
            context.contentResolver.query(
                smsUri,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                    Telephony.Sms.THREAD_ID
                ),
                "date > ?",
                arrayOf(minTimestamp.toString()),
                "date ASC"
            )?.use { cursor ->
                val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIndex = cursor.getColumnIndex(Telephony.Sms.TYPE)
                val threadIdIndex = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)

                while (cursor.moveToNext()) {
                    val rawAddress = if (addressIndex != -1) cursor.getString(addressIndex) else null
                    val rawDate = if (dateIndex != -1) cursor.getLong(dateIndex) else 0L
                    val type = if (typeIndex != -1) cursor.getInt(typeIndex) else 1
                    val threadId = if (threadIdIndex != -1) cursor.getLong(threadIdIndex) else null

                    val dateMs = SmsContentObserver.normalizeSmsTimestamp(rawDate)
                    val resolvedAddress = SmsContentObserver.resolveAddress(context, rawAddress, threadId)

                    for (reminder in pendingReminders) {
                        if (dateMs > reminder.timestamp) {
                            val matchesAddress = resolvedAddress != null && isPhoneNumberMatch(resolvedAddress, reminder.phoneNumber)
                            val matchesRaw = rawAddress != null && isPhoneNumberMatch(rawAddress, reminder.phoneNumber)
                            val matchesThread = threadId != null && reminder.threadId > 0 && threadId == reminder.threadId

                            if (matchesAddress || matchesRaw || matchesThread) {
                                handleIncomingAndReplyText(
                                    senderOrThreadId = resolvedAddress ?: rawAddress ?: reminder.phoneNumber,
                                    direction = MessageDirection.OUTGOING_REPLY,
                                    timestamp = dateMs,
                                    context = context
                                )
                                break
                            }
                        }
                    }
                }
            }

            val mmsUri = Uri.parse("content://mms")
            val minMmsTime = minTimestamp / 1000L
            context.contentResolver.query(
                mmsUri,
                arrayOf(
                    Telephony.Mms._ID,
                    Telephony.Mms.DATE,
                    Telephony.Mms.THREAD_ID,
                    Telephony.Mms.MESSAGE_BOX,
                    "m_type"
                ),
                "date > ?",
                arrayOf(minMmsTime.toString()),
                "date ASC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(Telephony.Mms._ID)
                val dateIndex = cursor.getColumnIndex(Telephony.Mms.DATE)
                val threadIdIndex = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)

                while (cursor.moveToNext()) {
                    val mmsId = if (idIndex != -1) cursor.getLong(idIndex) else 0L
                    val rawDate = if (dateIndex != -1) cursor.getLong(dateIndex) else 0L
                    val threadId = if (threadIdIndex != -1) cursor.getLong(threadIdIndex) else null

                    val dateMs = SmsContentObserver.normalizeMmsTimestamp(rawDate)

                    for (reminder in pendingReminders) {
                        if (dateMs > reminder.timestamp) {
                            var matches = false
                            if (threadId != null && reminder.threadId > 0 && threadId == reminder.threadId) {
                                matches = true
                            } else if (mmsId > 0) {
                                val addresses = SmsContentObserver.getAddressesForThread(context, threadId ?: 0L)
                                for (addr in addresses) {
                                    if (isPhoneNumberMatch(addr, reminder.phoneNumber)) {
                                        matches = true
                                        break
                                    }
                                }
                            }
                            if (matches) {
                                handleIncomingAndReplyText(
                                    senderOrThreadId = reminder.phoneNumber,
                                    direction = MessageDirection.OUTGOING_REPLY,
                                    timestamp = dateMs,
                                    context = context
                                )
                                break
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ReminderRepository", "Error in checkAndDismissOutgoingResponses", e)
        }
    }
}


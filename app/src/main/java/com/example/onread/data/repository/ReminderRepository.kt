package com.example.onread.data.repository

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.dao.ReminderDao
import com.example.onread.data.entity.ReminderEntity
import com.example.onread.util.MessageDeduplicator
import com.example.onread.util.NotificationHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ReminderRepository(
    private val reminderDao: ReminderDao
) {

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

    /**
     * Replaces pending reminders for one incoming conversation and inserts the
     * new reminder while holding the process-wide replacement lock.  A valid
     * thread ID is authoritative; phone matching is used only when the
     * incoming message has no usable thread ID.
     */
    suspend fun replacePendingReminderForIncomingMessage(
        context: Context,
        reminder: ReminderEntity
    ): Long = replacementMutex.withLock {
        val sourceType = reminder.sourceType
        val sourceMessageId = reminder.sourceMessageId
        if (!sourceType.isNullOrBlank() && !sourceMessageId.isNullOrBlank()) {
            val existing = reminderDao.getReminderBySource(sourceType, sourceMessageId)
            if (existing != null) {
                Log.d(
                    "ONREAD_CONSISTENCY",
                    "Skipping duplicate incoming source: type=$sourceType, " +
                        "sourceMessageId=$sourceMessageId, existingReminderId=${existing.id}, " +
                        "status=${existing.status}"
                )
                return@withLock -1L
            }
        }

        // The notification listener is a fallback source. If the provider
        // later delivers the same message with its real ID/thread, canonicalize
        // the existing fallback row instead of creating a second reminder.
        if (sourceType == "SMS" || sourceType == "MMS") {
            val recentFallback = reminderDao.getRemindersSince(reminder.timestamp - SOURCE_RECONCILIATION_WINDOW_MS)
                .firstOrNull { existing ->
                    existing.sourceType == "RCS" &&
                        kotlin.math.abs(existing.timestamp - reminder.timestamp) <= SOURCE_RECONCILIATION_WINDOW_MS &&
                        sameMessageBody(existing.messageBody, reminder.messageBody)
                }
            if (recentFallback != null) {
                reminderDao.updateReminder(
                    recentFallback.copy(
                        phoneNumber = reminder.phoneNumber,
                        contactName = reminder.contactName,
                        timestamp = reminder.timestamp,
                        triggerTime = reminder.triggerTime,
                        threadId = reminder.threadId,
                        sourceType = reminder.sourceType,
                        sourceMessageId = reminder.sourceMessageId
                    )
                )
                Log.d(
                    "ONREAD_CONSISTENCY",
                    "Canonicalized fallback RCS reminder ID ${recentFallback.id} to " +
                        "${reminder.sourceType}/${reminder.sourceMessageId}, threadId=${reminder.threadId}"
                )
                return@withLock -1L
            }
        }

        val pendingReminders = reminderDao.getActiveRemindersList()
        val matchingReminders = pendingReminders.filter { oldReminder ->
            // A provider thread ID is the conversation identity.  In a group
            // thread the sender changes from message to message, so requiring
            // the phone number here leaves stale reminders behind.
            if (reminder.threadId > 0L) {
                oldReminder.threadId == reminder.threadId ||
                    (oldReminder.threadId <= 0L &&
                        isPhoneNumberMatch(oldReminder.phoneNumber, reminder.phoneNumber))
            } else {
                isPhoneNumberMatch(oldReminder.phoneNumber, reminder.phoneNumber)
            }
        }

        Log.d(
            "ONREAD_CONSISTENCY",
            "Incoming sourceType=${reminder.sourceType}, sourceMessageId=${reminder.sourceMessageId}, " +
                "sender=${reminder.phoneNumber}, threadId=${reminder.threadId}; " +
                "matching contact/thread IDs=${matchingReminders.map { it.id }}; " +
                "preserved unrelated pending IDs=${pendingReminders.map { it.id } - matchingReminders.map { it.id }.toSet()}"
        )

        for (oldReminder in matchingReminders) {
            NotificationHelper.cancelReminderAlarm(context, oldReminder.id)
            try {
                NotificationManagerCompat.from(context).cancel(oldReminder.id.toInt())
                Log.d("ONREAD_CONSISTENCY", "Cancelled notification ID ${oldReminder.id}")
            } catch (e: Exception) {
                Log.w("ONREAD_CONSISTENCY", "Failed to cancel notification ID ${oldReminder.id}", e)
            }
            reminderDao.updateReminder(oldReminder.copy(status = "DISMISSED"))
            Log.d("ONREAD_CONSISTENCY", "Dismissed old reminder ID ${oldReminder.id}")
        }

        val newId = reminderDao.insertReminder(reminder)
        if (newId <= 0L) {
            Log.d(
                "ONREAD_CONSISTENCY",
                "Skipped duplicate database insert for sourceType=${reminder.sourceType}, " +
                    "sourceMessageId=${reminder.sourceMessageId}"
            )
            return@withLock -1L
        }
        Log.d(
            "ONREAD_CONSISTENCY",
            "Inserted newest reminder ID $newId for sender=${reminder.phoneNumber}, threadId=${reminder.threadId}"
        )
        NotificationHelper.scheduleReminderAlarm(context, newId, reminder.triggerTime)
        Log.d("ONREAD_CONSISTENCY", "Scheduled alarm for newest reminder ID $newId")
        newId
    }

    suspend fun insertReminder(
        reminder: ReminderEntity,
        skipDeduplication: Boolean = false
    ): Long = insertionMutex.withLock {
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

    suspend fun dismissPendingRemindersForNumber(
        phoneNumber: String
    ) {
        dismissPendingRemindersForNumber(
            context = null,
            phoneNumber = phoneNumber,
            exceptReminderId = null
        )
    }

    suspend fun dismissPendingRemindersForNumber(
        context: Context?,
        phoneNumber: String,
        exceptReminderId: Long? = null
    ) {
        if (phoneNumber.isBlank()) {
            return
        }

        val pendingReminders =
            reminderDao.getPendingRemindersList()

        for (reminder in pendingReminders) {
            if (reminder.id == exceptReminderId) {
                continue
            }

            if (
                isPhoneNumberMatch(
                    reminder.phoneNumber,
                    phoneNumber
                )
            ) {
                reminderDao.updateReminder(
                    reminder.copy(status = "DISMISSED")
                )
                Log.d(
                    "ONREAD_CONSISTENCY",
                    "Reminder ID ${reminder.id} status changed ${reminder.status} -> DISMISSED; " +
                        "reason=outgoing message for normalized phone=$phoneNumber"
                )

                if (context != null) {
                    NotificationHelper.cancelReminderAlarm(
                        context,
                        reminder.id
                    )

                    try {
                        NotificationManagerCompat
                            .from(context)
                            .cancel(reminder.id.toInt())
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /** Dismiss active individual reminders when a provider changes thread identity. */
    suspend fun dismissActiveRemindersForNumber(
        context: Context,
        phoneNumber: String
    ): Boolean {
        if (phoneNumber.isBlank()) return false

        val matches = reminderDao.getActiveRemindersList().filter { reminder ->
            isPhoneNumberMatch(reminder.phoneNumber, phoneNumber)
        }
        for (reminder in matches) {
            reminderDao.updateReminder(reminder.copy(status = "DISMISSED"))
            NotificationHelper.cancelReminderAlarm(context, reminder.id)
            try {
                NotificationManagerCompat.from(context).cancel(reminder.id.toInt())
            } catch (_: Exception) {
            }
            Log.d(
                "ONREAD_CONSISTENCY",
                "Dismissed active individual reminder ID ${reminder.id} by phone=$phoneNumber"
            )
        }
        return matches.isNotEmpty()
    }

    /**
     * Dismisses the current pending reminder for an outgoing response.  The
     * lookup is deliberately done against the live pending rows, rather than
     * an ID retained from the incoming message that may already be replaced.
     */
    suspend fun dismissPendingRemindersForConversation(
        context: Context,
        phoneNumber: String,
        threadId: Long = 0L
    ) {
        if (phoneNumber.isBlank()) return

        val pendingReminders = reminderDao.getPendingRemindersList()
        val matches = pendingReminders.filter { reminder ->
            val sameConversation = threadId <= 0L ||
                reminder.threadId <= 0L ||
                reminder.threadId == threadId
            sameConversation && isPhoneNumberMatch(reminder.phoneNumber, phoneNumber)
        }

        if (matches.isEmpty()) {
            Log.d(
                "ONREAD_CONSISTENCY",
                "No pending reminder matched outgoing response: phone=$phoneNumber, threadId=$threadId"
            )
            return
        }

        for (reminder in matches) {
            reminderDao.updateReminder(reminder.copy(status = "DISMISSED"))
            NotificationHelper.cancelReminderAlarm(context, reminder.id)
            try {
                NotificationManagerCompat.from(context).cancel(reminder.id.toInt())
            } catch (_: Exception) {
            }
            Log.d(
                "ONREAD_CONSISTENCY",
                "Dismissed reminder ID ${reminder.id} after outgoing response; " +
                    "phone=$phoneNumber, threadId=$threadId"
            )
        }
    }

    /**
     * Dismiss only the incoming message answered by one outgoing message.
     * The provider's message ID is not a foreign key on outgoing rows, so the
     * closest preceding pending incoming row is the stable lifecycle record.
     * A thread ID is authoritative for group chats; phone matching is used for
     * one-to-one conversations without a usable thread ID.
     */
    suspend fun dismissPendingReminderForResponse(
        context: Context,
        phoneNumber: String,
        threadId: Long,
        responseTimestamp: Long
    ): Boolean {
        val activeReminders = reminderDao.getActiveRemindersList()
        val matched = activeReminders
            .filter { reminder ->
                matchesOutgoingResponse(
                    reminder = reminder,
                    phoneNumber = phoneNumber,
                    threadId = threadId,
                    responseTimestamp = responseTimestamp
                )
            }
            .maxWithOrNull(
                compareBy<ReminderEntity> {
                    // Prefer rows observed before the response. The small
                    // forward tolerance handles provider timestamp skew.
                    if (it.timestamp <= responseTimestamp) 1 else 0
                }.thenByDescending { it.timestamp }
            ) ?: return false

        // Match merge 49: a reply completes the reminder by marking it
        // dismissed, while the dashboard removes it from the pending list.
        reminderDao.updateReminder(matched.copy(status = "DISMISSED"))
        NotificationHelper.cancelReminderAlarm(context, matched.id)
        try {
            NotificationManagerCompat.from(context).cancel(matched.id.toInt())
        } catch (_: Exception) {
        }
        Log.d(
            "ONREAD_CONSISTENCY",
            "Dismissed reminder ID ${matched.id} for outgoing response; " +
                "threadId=$threadId, phone=$phoneNumber, sourceMessageId=${matched.sourceMessageId}"
        )
        return true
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

    /**
     * Dismisses pending reminders when a user replies to or opens a text conversation.
     * Matches pending reminders broadly by:
     * 1) Contact name (title)
     * 2) Raw digits
     * 3) Last 10 digits of phone number or contact name
     * 4) Thread ID
     */
    suspend fun onUserRepliedToText(
        identifier: String,
        replyTimestamp: Long = System.currentTimeMillis(),
        context: Context? = null,
        threadId: Long = 0L
    ) {
        val cleanedIdentifier = identifier.trim()
        if (cleanedIdentifier.isBlank() && threadId <= 0L) return

        val pendingReminders = reminderDao.getPendingRemindersList()
        if (pendingReminders.isEmpty()) return

        val inputDigits = cleanedIdentifier.filter { it.isDigit() }
        val last10Digits = if (inputDigits.length >= 10) inputDigits.takeLast(10) else null
        val parsedThreadId = cleanedIdentifier.toLongOrNull()

        val matchingReminders = pendingReminders.filter { reminder ->
            // 1. Thread ID match
            val matchesThreadId = (threadId > 0L && reminder.threadId == threadId) ||
                    (parsedThreadId != null && parsedThreadId > 0L && reminder.threadId == parsedThreadId)

            if (matchesThreadId) return@filter true

            // 2. Contact Name (title) match (exact, case-insensitive, or substring)
            val reminderNameClean = reminder.contactName.trim()
            val matchesName = reminderNameClean.equals(cleanedIdentifier, ignoreCase = true) ||
                    (reminderNameClean.isNotEmpty() && cleanedIdentifier.isNotEmpty() &&
                            (reminderNameClean.contains(cleanedIdentifier, ignoreCase = true) ||
                             cleanedIdentifier.contains(reminderNameClean, ignoreCase = true)))

            if (matchesName) return@filter true

            // 3. Raw digits / Phone number match
            val reminderDigits = reminder.phoneNumber.filter { it.isDigit() }
            val nameDigits = reminder.contactName.filter { it.isDigit() }

            val matchesRawDigits = inputDigits.isNotEmpty() && (
                    (reminderDigits.isNotEmpty() && reminderDigits == inputDigits) ||
                    (nameDigits.isNotEmpty() && nameDigits == inputDigits) ||
                    isPhoneNumberMatch(reminder.phoneNumber, cleanedIdentifier)
            )

            if (matchesRawDigits) return@filter true

            // 4. Last 10 digits match
            val matchesLast10 = last10Digits != null && (
                    (reminderDigits.length >= 10 && reminderDigits.takeLast(10) == last10Digits) ||
                    (nameDigits.length >= 10 && nameDigits.takeLast(10) == last10Digits)
            )

            matchesLast10
        }

        if (matchingReminders.isEmpty()) {
            Log.d(
                "ONREAD_REASON",
                "No pending reminder matched reply/open for identifier='$identifier', threadId=$threadId"
            )
            return
        }

        for (reminder in matchingReminders) {
            reminderDao.updateReminder(reminder.copy(status = "DISMISSED"))
            if (context != null) {
                NotificationHelper.cancelReminderAlarm(context, reminder.id)
                try {
                    NotificationManagerCompat.from(context).cancel(reminder.id.toInt())
                } catch (_: Exception) {
                }
            }
            Log.d(
                "ONREAD_REASON",
                "Dismissed pending reminder ID ${reminder.id} for $identifier via reply/open event"
            )
        }
    }

    companion object {
        private val replacementMutex = Mutex()
        private const val SOURCE_RECONCILIATION_WINDOW_MS = 60_000L
        private const val RESPONSE_TIMESTAMP_TOLERANCE_MS = 10_000L

        /** Match one outgoing response to one incoming reminder row. */
        fun matchesOutgoingResponse(
            reminder: ReminderEntity,
            phoneNumber: String,
            threadId: Long,
            responseTimestamp: Long
        ): Boolean {
            val sameConversation = if (threadId > 0L) {
                // A real thread ID is authoritative for group chats. Legacy
                // rows without one may still use their participant number.
                reminder.threadId == threadId ||
                    (reminder.threadId <= 0L &&
                        isPhoneNumberMatch(reminder.phoneNumber, phoneNumber))
            } else {
                isPhoneNumberMatch(reminder.phoneNumber, phoneNumber)
            }

            return sameConversation &&
                reminder.timestamp <= responseTimestamp + RESPONSE_TIMESTAMP_TOLERANCE_MS
        }

        private fun sameMessageBody(first: String, second: String): Boolean {
            fun normalize(value: String): String =
                value.trim().replace(Regex("\\s+"), " ").lowercase()
            return normalize(first) == normalize(second)
        }

        @Volatile
        private var INSTANCE: ReminderRepository? = null

        fun getInstance(context: Context): ReminderRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ReminderRepository(
                    AppDatabase.getDatabase(context.applicationContext).reminderDao()
                ).also { INSTANCE = it }
            }
        }

        fun isPhoneNumberMatch(
            num1: String,
            num2: String
        ): Boolean {
            if (num1 == num2) {
                return true
            }

            val digits1 = num1.filter { it.isDigit() }
            val digits2 = num2.filter { it.isDigit() }

            if (digits1.isEmpty() || digits2.isEmpty()) {
                return false
            }

            if (digits1 == digits2) {
                return true
            }

            // Accept a country-code variant only when both values are full
            // phone numbers. Never match arbitrary partial suffixes.
            return digits1.length >= 10 &&
                digits2.length >= 10 &&
                digits1.takeLast(10) == digits2.takeLast(10)
        }
    }
}

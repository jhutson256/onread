package com.example.onread.service

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.entity.ContactSettingEntity
import com.example.onread.data.entity.ReminderEntity
import com.example.onread.data.repository.ReminderRepository
import com.example.onread.data.repository.SettingsRepository
import com.example.onread.receiver.ReminderAlarmReceiver
import com.example.onread.util.ContactSyncHelper
import com.example.onread.util.ReminderSchedulingHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class RcsNotificationListenerService : NotificationListenerService() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val packageName = sbn.packageName ?: return
        val defaultSmsPackage = Telephony.Sms.getDefaultSmsPackage(this)

        if (!isMessagingApp(packageName, defaultSmsPackage)) {
            return
        }

        val notification = sbn.notification ?: return
        val (rawTitle, _) = extractTitleAndText(notification)
        if (rawTitle.isNullOrBlank()) return

        serviceScope.launch {
            try {
                val database = AppDatabase.getDatabase(applicationContext)
                val contactDao = database.contactDao()
                val settingsRepository = SettingsRepository(applicationContext)
                val savedContactsOnly = settingsRepository.savedContactsOnlyFlow.first()
                val defaultContactReminderEnabled = settingsRepository.defaultContactReminderEnabled.first()
                val allContacts = contactDao.getAllContactSettings().first()
                val cleanedTitle = rawTitle.replace(
                    Regex("^(To:|Sent to:|You:)\\s*", RegexOption.IGNORE_CASE), ""
                ).trim()
                val contactSetting = resolveContactSetting(
                    context = applicationContext,
                    rawTitle = cleanedTitle.ifEmpty { rawTitle },
                    allContacts = allContacts,
                    savedContactsOnly = savedContactsOnly,
                    defaultContactReminderEnabled = defaultContactReminderEnabled
                )
                val numberToDismiss = contactSetting?.phoneNumber ?: cleanedTitle.ifEmpty { rawTitle }
                val reminderRepository = ReminderRepository(database.reminderDao())
                reminderRepository.dismissPendingRemindersForNumber(applicationContext, numberToDismiss)
                if (contactSetting != null && contactSetting.phoneNumber != rawTitle) {
                    reminderRepository.dismissPendingRemindersForNumber(applicationContext, rawTitle)
                }
                Log.d(TAG, "onNotificationRemoved: Dismissed pending reminders for '$numberToDismiss' from $packageName")
            } catch (e: Exception) {
                Log.e(TAG, "Error handling onNotificationRemoved for $packageName", e)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val packageName = sbn.packageName ?: return
        val defaultSmsPackage = Telephony.Sms.getDefaultSmsPackage(this)

        if (!isMessagingApp(packageName, defaultSmsPackage)) {
            return
        }

        val notification = sbn.notification ?: return

        if (isIgnorableNotification(sbn, notification)) {
            Log.d(TAG, "Ignoring notification from $packageName: ongoing, summary, or non-message category")
            return
        }

        val (rawTitle, text) = extractTitleAndText(notification)
        val conversationTitle = extractConversationTitle(notification)
        val subject = notification.extras?.let {
            it.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
                ?: it.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
                ?: it.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()
                ?: it.getCharSequence("android.subject")?.toString()
        }?.trim()

        if (isOutgoingNotification(notification, rawTitle, text)) {
            Log.d(TAG, "Detected outgoing inline reply / sent notification from $packageName. Title: '$rawTitle'")
            val cleanedTitle = (rawTitle ?: "")
                .replace(Regex("^(To:|Sent to:|You:)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            if (cleanedTitle.isNotEmpty()) {
                serviceScope.launch {
                    try {
                        val database = AppDatabase.getDatabase(applicationContext)
                        val contactDao = database.contactDao()
                        val settingsRepository = SettingsRepository(applicationContext)
                        val savedContactsOnly = settingsRepository.savedContactsOnlyFlow.first()
                        val defaultContactReminderEnabled = settingsRepository.defaultContactReminderEnabled.first()
                        val allContacts = contactDao.getAllContactSettings().first()

                        val contactSetting = resolveContactSetting(
                            context = applicationContext,
                            rawTitle = cleanedTitle,
                            allContacts = allContacts,
                            savedContactsOnly = savedContactsOnly,
                            defaultContactReminderEnabled = defaultContactReminderEnabled
                        )

                        val recipientNumber = contactSetting?.phoneNumber ?: cleanedTitle
                        val reminderRepository = ReminderRepository(database.reminderDao())
                        reminderRepository.dismissPendingRemindersForNumber(applicationContext, recipientNumber)
                        if (contactSetting != null && contactSetting.phoneNumber != cleanedTitle) {
                            reminderRepository.dismissPendingRemindersForNumber(applicationContext, cleanedTitle)
                        }
                        Log.d(TAG, "Dismissed pending reminders for recipient: '$recipientNumber' (rawTitle='$rawTitle')")
                    } catch (e: Exception) {
                        Log.e(TAG, "Error dismissing pending reminders for outgoing notification from $packageName", e)
                    }
                }
            }
            return
        }

        if (rawTitle.isNullOrBlank() || (text.isNullOrBlank() && subject.isNullOrBlank())) {
            Log.d(TAG, "Skipping notification from $packageName: title or text/subject is null/blank")
            return
        }

        val postTime = if (sbn.postTime > 0) sbn.postTime else System.currentTimeMillis()

        serviceScope.launch {
            try {
                processRcsNotification(
                    rawTitle,
                    text,
                    subject,
                    conversationTitle,
                    postTime,
                    buildNotificationMessageId(notification, sbn.key, postTime, text),
                    isGroupNotification(notification, rawTitle)
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing RCS notification from $packageName", e)
            }
        }
    }

    private suspend fun processRcsNotification(
        rawTitle: String,
        messageText: String?,
        subject: String?,
        conversationTitle: String?,
        postTime: Long,
        sourceMessageId: String,
        isGroupChat: Boolean
    ) {
        // SMS/MMS/RCS messages that are written to the system provider are
        // already handled by SmsContentObserver, which has the authoritative
        // provider message ID and thread ID.  The notification listener is a
        // fallback for RCS messages absent from that provider.  Without this
        // guard one physical group message can create both a thread-based
        // reminder and a title/address-based reminder.
        if (hasMatchingProviderSms(messageText, postTime) ||
            hasRecentProviderReminder(messageText, postTime, reminderDao = AppDatabase.getDatabase(applicationContext).reminderDao())
        ) {
            if (isGroupChat) {
                updateProviderGroupReminderTitle(messageText, conversationTitle ?: "", postTime)
            }
            Log.d(TAG, "Skipping notification-only insert because provider already contains the message; title='$rawTitle'")
            return
        }

        val database = AppDatabase.getDatabase(applicationContext)
        val contactDao = database.contactDao()
        val reminderDao = database.reminderDao()
        val groupDao = database.groupDao()
        val settingsRepository = SettingsRepository(applicationContext)

        // A group conversation title is not an address-book contact.  It must
        // still enter the same reminder pipeline when saved-only mode is on.
        val savedContactsOnly = settingsRepository.savedContactsOnlyFlow.first() && !isGroupChat
        val defaultDelay = settingsRepository.defaultDelayMinutesFlow.first()
        val defaultContactReminderEnabled = settingsRepository.defaultContactReminderEnabled.first()

        val allContacts = contactDao.getAllContactSettings().first()

        val contactSetting = if (isGroupChat) {
            ContactSettingEntity(
                contactId = "group_notification_${postTime}",
                phoneNumber = "",
                displayName = conversationTitle?.takeIf { it.isNotBlank() }
                    ?: "Group conversation",
                isReminderEnabled = defaultContactReminderEnabled,
                customDelayMinutes = null,
                isSavedContact = false
            )
        } else {
            resolveContactSetting(
                context = applicationContext,
                rawTitle = rawTitle,
                allContacts = allContacts,
                savedContactsOnly = savedContactsOnly,
                defaultContactReminderEnabled = defaultContactReminderEnabled
            )
        }

        if (contactSetting == null) {
            Log.d(TAG, "Skipping notification for '$rawTitle': Could not resolve contact or rejected by savedContactsOnly")
            return
        }

        val groups = groupDao.getAllGroups().first()
        val group = groups.find { it.id == contactSetting.groupId }

        val resolved = ReminderSchedulingHelper.resolveSettings(
            contact = contactSetting,
            group = group,
            defaultDelayMinutes = defaultDelay,
            timestampMs = postTime
        )

        if (!resolved.isReminderEnabled) {
            Log.d(TAG, "Skipping notification for '${contactSetting.displayName}': Reminders disabled for contact or group")
            return
        }

        // Save/insert contact if not already saved in Room DB
        if (!isGroupChat && allContacts.none { it.contactId == contactSetting.contactId }) {
            contactDao.insertContactSetting(contactSetting)
            Log.d(TAG, "Inserted new ContactSettingEntity for '${contactSetting.displayName}' (${contactSetting.phoneNumber})")
        } else if (isGroupChat) {
            Log.d(TAG, "Processing group RCS conversation '${contactSetting.displayName}' without creating a participant contact")
        }

        val triggerTime = resolved.triggerTime
        val finalMessageText = if (!messageText.isNullOrBlank()) {
            messageText
        } else if (!subject.isNullOrBlank()) {
            subject
        } else {
            "[RCS message]"
        }

        val reminder = ReminderEntity(
            phoneNumber = contactSetting.phoneNumber,
            contactName = contactSetting.displayName,
            messageBody = finalMessageText,
            timestamp = postTime,
            triggerTime = triggerTime,
            status = "PENDING",
            sourceType = "RCS",
            sourceMessageId = sourceMessageId
        )

        val reminderRepository = ReminderRepository(reminderDao)
        // RCS notifications do not expose a reliable thread ID here, so the
        // repository falls back to exact normalized phone matching.
        val reminderId = reminderRepository.replacePendingReminderForIncomingMessage(
            context = applicationContext,
            reminder = reminder
        )
        if (reminderId <= 0L) {
            Log.d(TAG, "Could not create replacement reminder for ${contactSetting.displayName}")
            return
        }

        Log.d(TAG, "Inserted ReminderEntity ID $reminderId for RCS notification from ${contactSetting.displayName}")

    }

    /**
     * The SMS/MMS observer owns provider-backed reminders so RCS notifications
     * do not create a second row. Use the notification's conversation title to
     * label that existing group reminder instead of leaving "Group
     * conversation" as its display name.
     */
    private suspend fun updateProviderGroupReminderTitle(
        messageText: String?,
        conversationTitle: String,
        postTime: Long
    ) {
        if (messageText.isNullOrBlank() || conversationTitle.isBlank()) return

        val reminderDao = AppDatabase.getDatabase(applicationContext).reminderDao()
        val normalizedMessage = messageText.trim().replace(Regex("\\s+"), " ")
        val reminder = reminderDao.getRemindersSince(postTime - 60_000L)
            .asSequence()
            .filter { candidate ->
                (candidate.sourceType == "SMS" || candidate.sourceType == "MMS") &&
                    kotlin.math.abs(candidate.timestamp - postTime) <= 60_000L &&
                    candidate.messageBody.trim().replace(Regex("\\s+"), " ")
                        .equals(normalizedMessage, ignoreCase = true)
            }
            .maxByOrNull { it.timestamp }

        if (reminder != null && reminder.contactName == "Group conversation") {
            reminderDao.updateReminder(reminder.copy(contactName = conversationTitle.trim()))
            Log.d(TAG, "Applied group conversation title '$conversationTitle' to provider reminder ID ${reminder.id}")
        }
    }

    private fun hasMatchingProviderSms(messageText: String?, postTime: Long): Boolean {
        if (messageText.isNullOrBlank() ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val start = (postTime - 60_000L).coerceAtLeast(0L)
        val end = postTime + 60_000L
        return try {
            contentResolver.query(
                Uri.parse("content://sms"),
                arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
                "date >= ? AND date <= ? AND type = ?",
                arrayOf(start.toString(), end.toString(), Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
                null
            )?.use { cursor ->
                val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
                while (cursor.moveToNext()) {
                    val providerBody = if (bodyIndex >= 0) cursor.getString(bodyIndex) else null
                    if (providerBody?.trim() == messageText.trim()) return@use true
                }
                false
            } ?: false
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to check provider for duplicate RCS message", e)
            false
        } catch (e: Exception) {
            Log.w(TAG, "Provider duplicate check failed", e)
            false
        }
    }

    private suspend fun hasRecentProviderReminder(
        messageText: String?,
        postTime: Long,
        reminderDao: com.example.onread.data.dao.ReminderDao
    ): Boolean {
        if (messageText.isNullOrBlank()) return false
        val cutoff = postTime - 60_000L
        return reminderDao.getRemindersSince(cutoff).any { reminder ->
            (reminder.sourceType == "SMS" || reminder.sourceType == "MMS") &&
                kotlin.math.abs(reminder.timestamp - postTime) <= 60_000L &&
                reminder.messageBody.trim().replace(Regex("\\s+"), " ").equals(
                messageText.trim().replace(Regex("\\s+"), " "),
                ignoreCase = true
            )
        }
    }

    companion object {
        private const val TAG = "RcsNotifListener"

        private val KNOWN_MESSAGING_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.samsung.android.mms",
            "com.android.mms",
            "com.verizon.messaging.vzmessages",
            "com.messaging.mms"
        )

        fun isMessagingApp(packageName: String?, defaultSmsPackage: String?): Boolean {
            if (packageName.isNullOrBlank()) return false
            if (!defaultSmsPackage.isNullOrBlank() && packageName.equals(defaultSmsPackage, ignoreCase = true)) {
                return true
            }
            return KNOWN_MESSAGING_PACKAGES.contains(packageName.lowercase())
        }

        fun isIgnorableNotification(sbn: StatusBarNotification, notification: Notification): Boolean {
            if (sbn.isOngoing || (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
                return true
            }
            if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
                return true
            }
            val extras = notification.extras
            if (extras != null && extras.getBoolean("android.isGroupSummary", false)) {
                return true
            }
            val category = notification.category
            if (category == Notification.CATEGORY_TRANSPORT ||
                category == Notification.CATEGORY_SERVICE ||
                category == Notification.CATEGORY_PROGRESS ||
                category == Notification.CATEGORY_SYSTEM ||
                category == Notification.CATEGORY_RECOMMENDATION ||
                category == Notification.CATEGORY_NAVIGATION
            ) {
                return true
            }
            return false
        }

        fun extractTitleAndText(notification: Notification): Pair<String?, String?> {
            val extras = notification.extras ?: return Pair(null, null)

            var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            if (title.isNullOrBlank()) {
                title = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
            }
            if (title.isNullOrBlank()) {
                title = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            }

            var text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            if (text.isNullOrBlank()) {
                text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            }

            if (text.isNullOrBlank()) {
                @Suppress("DEPRECATION")
                val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                if (!messages.isNullOrEmpty()) {
                    val lastMsg = messages.lastOrNull()
                    if (lastMsg is Bundle) {
                        text = lastMsg.getCharSequence("text")?.toString()
                    }
                }
            }

            return Pair(title?.trim(), text?.trim())
        }

        fun extractConversationTitle(notification: Notification): String? {
            return notification.extras
                ?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }

        fun buildNotificationMessageId(
            notification: Notification,
            notificationKey: String,
            postTime: Long,
            messageText: String?
        ): String {
            val messages = notification.extras?.getParcelableArray(Notification.EXTRA_MESSAGES)
            val lastMessage = messages?.lastOrNull() as? Bundle
            val messageTimestamp = lastMessage?.getLong("timestamp", 0L) ?: 0L
            val sender = lastMessage?.getCharSequence("sender")?.toString()?.trim().orEmpty()
            val stableTime = if (messageTimestamp > 0L) messageTimestamp else postTime
            val textHash = messageText?.trim()?.hashCode()?.toString(16) ?: "empty"
            return "$notificationKey:$stableTime:${sender.lowercase()}:$textHash"
        }

        fun isGroupNotification(notification: Notification, rawTitle: String?): Boolean {
            val extras = notification.extras ?: return false
            val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return false
            val senders = messages.mapNotNull { item ->
                (item as? Bundle)?.getCharSequence("sender")?.toString()?.trim()
            }.filter { it.isNotBlank() && !it.equals("You", ignoreCase = true) && !it.equals("Me", ignoreCase = true) }
                .distinctBy { it.lowercase() }
            val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
            val group = senders.size > 1 || (!conversationTitle.isNullOrBlank() &&
                !rawTitle.isNullOrBlank() &&
                !conversationTitle.equals(rawTitle.trim(), ignoreCase = true))
            if (group) {
                Log.d(TAG, "Detected group notification: title='$rawTitle', conversationTitle='$conversationTitle', participants=$senders")
            }
            return group
        }

        fun isOutgoingTitleOrText(rawTitle: String?, text: String?): Boolean {
            val cleanTitle = rawTitle?.trim() ?: ""
            val cleanText = text?.trim() ?: ""

            if (cleanText.startsWith("You: ", ignoreCase = true) ||
                cleanText.startsWith("Me: ", ignoreCase = true) ||
                cleanText.equals("Sent", ignoreCase = true) ||
                cleanText.startsWith("Sent ", ignoreCase = true) ||
                cleanText.startsWith("Delivered", ignoreCase = true) ||
                cleanText.startsWith("Message sent", ignoreCase = true)
            ) {
                return true
            }

            if (cleanTitle.startsWith("You: ", ignoreCase = true) ||
                cleanTitle.startsWith("To: ", ignoreCase = true) ||
                cleanTitle.startsWith("Sent to ", ignoreCase = true)
            ) {
                return true
            }

            return false
        }

        fun isOutgoingNotification(notification: Notification, rawTitle: String?, text: String?): Boolean {
            if (isOutgoingTitleOrText(rawTitle, text)) {
                return true
            }

            val extras = notification.extras ?: return false

            val remoteInputHistory = extras.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY)
            if (!remoteInputHistory.isNullOrEmpty()) {
                return true
            }

            @Suppress("DEPRECATION")
            val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (!messages.isNullOrEmpty()) {
                val lastMsg = messages.lastOrNull()
                if (lastMsg is Bundle) {
                    val sender = lastMsg.getCharSequence("sender")?.toString()?.trim()
                    if (sender == null || sender.equals("You", ignoreCase = true) || sender.equals("Me", ignoreCase = true)) {
                        @Suppress("DEPRECATION")
                        val person = lastMsg.getParcelable<Person>("sender_person")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && person != null) {
                            val personName = person.name
                            if (personName == null || personName.toString().isEmpty() || personName.toString().equals("You", ignoreCase = true)) {
                                return true
                            }
                        } else if (sender == null || sender.equals("You", ignoreCase = true) || sender.equals("Me", ignoreCase = true)) {
                            if (messages.size > 1 && (sender == null || sender.equals("You", ignoreCase = true))) {
                                return true
                            }
                        }
                    }
                }
            }

            return false
        }

        fun calculateTriggerTime(postTime: Long, delayMinutes: Int): Long {
            val baseTime = if (postTime > 0) postTime else System.currentTimeMillis()
            return baseTime + (delayMinutes * 60 * 1000L)
        }

        fun resolveContactSetting(
            context: Context,
            rawTitle: String,
            allContacts: List<ContactSettingEntity>,
            savedContactsOnly: Boolean,
            defaultContactReminderEnabled: Boolean
        ): ContactSettingEntity? {
            val cleanedTitle = rawTitle.trim()
            if (cleanedTitle.isEmpty()) return null

            val inputDigits = cleanedTitle.replace(Regex("[^0-9]"), "")
            val matchedSetting = allContacts.find { setting ->
                setting.displayName.equals(cleanedTitle, ignoreCase = true) ||
                        (inputDigits.isNotEmpty() && setting.phoneNumber.replace(Regex("[^0-9]"), "").let { settingDigits ->
                            settingDigits.isNotEmpty() && (settingDigits == inputDigits ||
                                    (inputDigits.length >= 10 && settingDigits.length >= 10 && inputDigits.takeLast(10) == settingDigits.takeLast(10)))
                        })
            }

            if (matchedSetting != null) {
                return matchedSetting
            }

            val phoneNumber: String
            val displayName: String

            val isPhoneNum = isLikelyPhoneNumber(cleanedTitle)
            if (isPhoneNum) {
                phoneNumber = cleanedTitle.replace(Regex("[^0-9+]"), "").ifEmpty { cleanedTitle }
                displayName = getContactNameFromSystem(context, cleanedTitle) ?: cleanedTitle
            } else {
                displayName = cleanedTitle
                val phoneFromSystem = getPhoneNumberFromName(context, cleanedTitle)
                phoneNumber = phoneFromSystem ?: cleanedTitle.replace(Regex("[^0-9+]"), "").ifEmpty { cleanedTitle }
            }

            val isSavedInSystem = ContactSyncHelper.isContactSaved(context, phoneNumber) ||
                    (getPhoneNumberFromName(context, displayName) != null)

            if (savedContactsOnly && !isSavedInSystem) {
                return null
            }

            val contactId = "rcs_notif_${System.currentTimeMillis()}_${phoneNumber.takeLast(6)}"
            return ContactSettingEntity(
                contactId = contactId,
                phoneNumber = phoneNumber,
                displayName = displayName,
                isReminderEnabled = defaultContactReminderEnabled,
                customDelayMinutes = null,
                isSavedContact = isSavedInSystem
            )
        }

        private fun isLikelyPhoneNumber(address: String): Boolean {
            val trimmed = address.trim()
            if (trimmed.contains("@") || trimmed.startsWith("+")) return true
            val digits = trimmed.filter { it.isDigit() }
            return digits.length >= 7
        }

        private fun getContactNameFromSystem(context: Context, phoneNumber: String): String? {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                return null
            }
            return try {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
                context.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            cursor.getString(nameIndex)
                        } else null
                    } else null
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun getPhoneNumberFromName(context: Context, displayName: String): String? {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                return null
            }
            return try {
                val cursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ? OR ${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                    arrayOf(displayName, "%$displayName%"),
                    null
                )
                cursor?.use {
                    if (it.moveToFirst()) {
                        val numIndex = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        if (numIndex != -1) {
                            val rawNum = it.getString(numIndex)
                            if (!rawNum.isNullOrBlank()) {
                                return rawNum.replace(Regex("[^0-9+]"), "")
                            }
                        }
                    }
                }
                null
            } catch (_: Exception) {
                null
            }
        }

        private fun scheduleReminderAlarm(context: Context, reminderId: Long, triggerTime: Long) {
            val alarmManager = context.getSystemService(ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
                putExtra("EXTRA_REMINDER_ID", reminderId)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                reminderId.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTime,
                    pendingIntent
                )
                Log.d(TAG, "Scheduled exact alarm for reminder ID $reminderId at $triggerTime")
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException setting exact alarm, falling back to standard alarm", e)
                try {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } catch (ex: Exception) {
                    Log.e(TAG, "Failed to schedule alarm for reminder ID $reminderId", ex)
                }
            }
        }
    }
}

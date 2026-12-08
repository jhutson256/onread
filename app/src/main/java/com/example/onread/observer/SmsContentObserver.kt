package com.example.onread.observer

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.provider.ContactsContract
import android.provider.Telephony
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class SmsContentObserver(
    handler: Handler,
    private val context: Context,
    private val database: AppDatabase,
) : ContentObserver(handler) {

    companion object {
        private const val TAG = "SmsContentObserver"
        private const val RCS_LOG_TAG = "ONREAD_RCS"

        const val PDU_HEADER_FROM = 137
        const val PDU_HEADER_TO = 151
        const val MMS_TYPE_RETRIEVE_CONF = 132
        const val MMS_TYPE_SEND_REQ = 128

        fun shouldProcessSms(savedContactsOnly: Boolean, isContactSaved: Boolean): Boolean {
            return !savedContactsOnly || isContactSaved
        }

        fun isIncomingMms(msgBox: Int, mType: Int): Boolean {
            return (msgBox == Telephony.Mms.MESSAGE_BOX_INBOX) || (mType == MMS_TYPE_RETRIEVE_CONF)
        }

        fun isOutgoingMms(msgBox: Int, mType: Int): Boolean {
            return (msgBox == Telephony.Mms.MESSAGE_BOX_SENT) || (mType == MMS_TYPE_SEND_REQ)
        }

        fun normalizeMmsTimestamp(rawDate: Long): Long {
            return when {
                rawDate <= 0 -> System.currentTimeMillis()
                rawDate < 10000000000L -> rawDate * 1000L
                else -> rawDate
            }
        }

        fun normalizeSmsTimestamp(rawDate: Long): Long {
            return when {
                rawDate <= 0 -> System.currentTimeMillis()
                rawDate < 10000000000L -> rawDate * 1000L
                else -> rawDate
            }
        }

        fun cleanMmsAddress(address: String?): String? {
            if (address.isNullOrBlank()) return null
            val stripped = address.replace(Regex("(?i)insert-address-token"), "").trim()
            if (stripped.isBlank()) return null
            if (stripped.contains("@")) {
                return stripped
            }
            val hasLeadingPlus = stripped.startsWith("+")
            val digitsOnly = stripped.filter { it.isDigit() }
            if (digitsOnly.isEmpty()) return null
            return if (hasLeadingPlus) "+$digitsOnly" else digitsOnly
        }

        fun determineMmsBody(extractedText: String?, subject: String?): String {
            if (!extractedText.isNullOrBlank()) {
                return extractedText.trim()
            }
            val cleanSubject = subject?.trim()
            if (!cleanSubject.isNullOrEmpty() &&
                !cleanSubject.equals("NoSubject", ignoreCase = true) &&
                !cleanSubject.equals("null", ignoreCase = true)
            ) {
                return cleanSubject
            }
            return "[Media / RCS message]"
        }

        fun isNewMessage(
            timestamp: Long,
            observerStartTime: Long,
            messageId: Long,
            initialMaxId: Long,
            gracePeriodMs: Long = 10000L
        ): Boolean {
            return timestamp >= (observerStartTime - gracePeriodMs) && messageId > initialMaxId
        }

        fun isLikelyPhoneNumber(address: String?): Boolean {
            if (address.isNullOrBlank()) return false
            val trimmed = address.trim()
            if (trimmed.contains("@") || trimmed.startsWith("+")) return true
            val digits = trimmed.filter { it.isDigit() }
            if (digits.length >= 5) return true
            return false
        }

        fun getCanonicalAddress(context: Context, idStr: String): String? {
            if (idStr.isBlank()) return null
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                return null
            }
            return try {
                val id = idStr.toLongOrNull() ?: return null
                val uri = Uri.parse("content://mms-sms/canonical-addresses/$id")
                context.contentResolver.query(
                    uri,
                    arrayOf("address"),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val addrIndex = cursor.getColumnIndex("address")
                        if (addrIndex != -1) {
                            val rawAddr = cursor.getString(addrIndex)
                            cleanMmsAddress(rawAddr)
                        } else null
                    } else null
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException fetching canonical address for id $idStr", e)
                null
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching canonical address for id $idStr", e)
                null
            }
        }

        fun getAddressesForThread(context: Context, threadId: Long): List<String> {
            if (threadId <= 0) return emptyList()
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                return emptyList()
            }
            val addresses = mutableListOf<String>()

            try {
                val uri = Uri.parse("content://mms-sms/conversations?simple=true")
                context.contentResolver.query(
                    uri,
                    arrayOf("recipient_ids"),
                    "_id = ?",
                    arrayOf(threadId.toString()),
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val recipientIdsIndex = cursor.getColumnIndex("recipient_ids")
                        if (recipientIdsIndex != -1) {
                            val recipientIdsStr = cursor.getString(recipientIdsIndex)
                            if (!recipientIdsStr.isNullOrBlank()) {
                                val ids = recipientIdsStr.split(" ", ",")
                                for (id in ids) {
                                    val trimmedId = id.trim()
                                    if (trimmedId.isNotEmpty()) {
                                        val addr = getCanonicalAddress(context, trimmedId)
                                        if (!addr.isNullOrBlank()) {
                                            addresses.add(addr)
                                        } else {
                                            cleanMmsAddress(trimmedId)?.let { cleanedId ->
                                                if (isLikelyPhoneNumber(cleanedId)) {
                                                    addresses.add(cleanedId)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException fetching addresses for threadId $threadId", e)
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching addresses for threadId $threadId", e)
            }

            if (addresses.isEmpty()) {
                try {
                    val threadUri = Uri.parse("content://mms-sms/conversations/$threadId/recipients")
                    context.contentResolver.query(
                        threadUri,
                        arrayOf("address"),
                        null, null, null
                    )?.use { cursor ->
                        val addrIndex = cursor.getColumnIndex("address")
                        while (cursor.moveToNext()) {
                            if (addrIndex != -1) {
                                val rawAddr = cursor.getString(addrIndex)
                                cleanMmsAddress(rawAddr)?.let { cleaned ->
                                    val canonical = if (cleaned.all { it.isDigit() }) getCanonicalAddress(context, cleaned) else null
                                    addresses.add(canonical ?: cleaned)
                                }
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "SecurityException fetching thread recipients for threadId $threadId", e)
                } catch (e: Exception) {
                    Log.w(TAG, "Error fetching thread recipients for threadId $threadId", e)
                }
            }

            if (addresses.isEmpty()) {
                try {
                    val smsUri = Uri.parse("content://sms")
                    context.contentResolver.query(
                        smsUri,
                        arrayOf("address"),
                        "thread_id = ? AND address IS NOT NULL AND address != ''",
                        arrayOf(threadId.toString()),
                        "date DESC LIMIT 5"
                    )?.use { cursor ->
                        val addrIndex = cursor.getColumnIndex("address")
                        while (cursor.moveToNext()) {
                            if (addrIndex != -1) {
                                val rawAddr = cursor.getString(addrIndex)
                                cleanMmsAddress(rawAddr)?.let { cleaned ->
                                    val canonical = if (cleaned.all { it.isDigit() }) getCanonicalAddress(context, cleaned) else null
                                    val finalAddr = canonical ?: cleaned
                                    if (isLikelyPhoneNumber(finalAddr)) {
                                        if (addresses.none { existing ->
                                                existing.equals(finalAddr, ignoreCase = true)
                                            }
                                        ) {
                                            addresses.add(finalAddr)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "SecurityException querying content://sms for threadId $threadId", e)
                } catch (e: Exception) {
                    Log.w(TAG, "Error querying content://sms for threadId $threadId", e)
                }
            }

            return addresses
        }

        fun resolveAddress(context: Context, rawAddress: String?, threadId: Long?): String? {
            val cleaned = cleanMmsAddress(rawAddress)

            // Some providers expose the conversation/thread ID in ADDRESS.
            // Do not mistake that token for a phone number or a participant.
            if (threadId != null && threadId > 0L && cleaned?.toLongOrNull() == threadId) {
                return "thread:$threadId"
            }

            if (!cleaned.isNullOrBlank()) {
                if (cleaned.all { it.isDigit() }) {
                    val canonical = getCanonicalAddress(context, cleaned)
                    if (!canonical.isNullOrBlank()) {
                        return canonical
                    }
                    if (isLikelyPhoneNumber(cleaned)) {
                        return cleaned
                    }
                } else {
                    return cleaned
                }
            }

            val effectiveThreadId = threadId ?: cleaned?.toLongOrNull()
            if (effectiveThreadId != null && effectiveThreadId > 0) {
                val threadAddresses = getAddressesForThread(context, effectiveThreadId)
                if (threadAddresses.isNotEmpty()) {
                    return threadAddresses.first()
                }
            }

            // Some group/RCS providers leave ADDRESS empty or put only a
            // participant token there.  Keep the conversation processable
            // when the provider did give us a stable thread identity.
            if (effectiveThreadId != null && effectiveThreadId > 0L &&
                cleaned != null && !isLikelyPhoneNumber(cleaned)
            ) {
                // Some providers put the conversation row ID in ADDRESS.
                // Keep it as a conversation identity, never as a phone
                // number that could later be used in an smsto: URI.
                return "thread:$effectiveThreadId"
            }

            return cleaned?.ifEmpty { null }
                ?: threadId?.takeIf { it > 0L }?.let { "thread:$it" }
        }
    }

    private val scope = CoroutineScope(Dispatchers.IO)
    private val lastProcessedSmsId = AtomicLong(-1L)
    private val lastProcessedMmsId = AtomicLong(-1L)

    @Volatile
    var initialMaxSmsId: Long = -1L
        private set

    @Volatile
    var initialMaxMmsId: Long = -1L
        private set

    val observerStartTime: Long = System.currentTimeMillis()

    init {
        scope.launch {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "READ_SMS permission not granted. Skipping initial max ID initialization.")
                return@launch
            }
            try {
                val smsCursor = context.contentResolver.query(
                    Uri.parse("content://sms"),
                    arrayOf(Telephony.Sms._ID),
                    null, null,
                    "_id DESC LIMIT 1"
                )
                smsCursor?.use {
                    if (it.moveToFirst()) {
                        val idIndex = it.getColumnIndex(Telephony.Sms._ID)
                        if (idIndex != -1) {
                            val maxId = it.getLong(idIndex)
                            initialMaxSmsId = maxId
                            lastProcessedSmsId.set(maxId)
                        }
                    }
                }
                Log.d(TAG, "Initialized initialMaxSmsId=$initialMaxSmsId, lastProcessedSmsId=${lastProcessedSmsId.get()}, observerStartTime=$observerStartTime")
                Log.d(RCS_LOG_TAG, "Initialized SMS/RCS observer: initialMaxSmsId=$initialMaxSmsId, observerStartTime=$observerStartTime")
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException initializing last processed SMS pointer", e)
            } catch (e: Exception) {
                Log.e(TAG, "Error initializing last processed SMS pointer", e)
            }

            try {
                val mmsCursor = context.contentResolver.query(
                    Uri.parse("content://mms"),
                    arrayOf(Telephony.Mms._ID),
                    null, null,
                    "_id DESC LIMIT 1",
                )
                mmsCursor?.use {
                    if (it.moveToFirst()) {
                        val idIndex = it.getColumnIndex(Telephony.Mms._ID)
                        if (idIndex != -1) {
                            val maxId = it.getLong(idIndex)
                            initialMaxMmsId = maxId
                            lastProcessedMmsId.set(maxId)
                        }
                    }
                }
                Log.d(TAG, "Initialized initialMaxMmsId=$initialMaxMmsId, lastProcessedMmsId=${lastProcessedMmsId.get()}, observerStartTime=$observerStartTime")
                Log.d(RCS_LOG_TAG, "Initialized MMS observer: initialMaxMmsId=$initialMaxMmsId, observerStartTime=$observerStartTime")
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException initializing last processed MMS pointer", e)
            } catch (e: Exception) {
                Log.e(TAG, "Error initializing last processed MMS pointer", e)
            }
        }
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        Log.d("ONREAD_CONSISTENCY", "ContentObserver onChange fired for URI: $uri, selfChange: $selfChange")
        pollLatestSms()
        pollLatestMms()
        checkThreadUpdatesForUri(uri)
    }

    override fun onChange(selfChange: Boolean) {
        super.onChange(selfChange)
        Log.d("ONREAD_CONSISTENCY", "ContentObserver onChange fired (no URI), selfChange: $selfChange")
        pollLatestSms()
        pollLatestMms()
        checkThreadUpdatesForUri(null)
    }

    private fun pollLatestSms() {
        scope.launch {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                Log.d("ONREAD_CONSISTENCY", "READ_SMS permission not granted. Skipping pollLatestSms.")
                return@launch
            }
            try {
                if (lastProcessedSmsId.get() == -1L) {
                    try {
                        val smsCursor = context.contentResolver.query(
                            Uri.parse("content://sms"),
                            arrayOf(Telephony.Sms._ID),
                            null, null,
                            "_id DESC LIMIT 1"
                        )
                        smsCursor?.use {
                            if (it.moveToFirst()) {
                                val idIndex = it.getColumnIndex(Telephony.Sms._ID)
                                if (idIndex != -1) {
                                    val maxId = it.getLong(idIndex)
                                    initialMaxSmsId = maxId
                                    lastProcessedSmsId.set(maxId)
                                }
                            } else {
                                initialMaxSmsId = 0L
                                lastProcessedSmsId.set(0L)
                            }
                        }
                    } catch (e: SecurityException) {
                        Log.w(TAG, "SecurityException initializing last processed SMS pointer", e)
                        return@launch
                    } catch (e: Exception) {
                        Log.e(TAG, "Error initializing last processed SMS pointer", e)
                        return@launch
                    }
                }

                val currentLastId = lastProcessedSmsId.get()
                val cursor = context.contentResolver.query(
                    Uri.parse("content://sms"),
                    arrayOf(
                        Telephony.Sms._ID,
                        Telephony.Sms.ADDRESS,
                        Telephony.Sms.BODY,
                        Telephony.Sms.DATE,
                        Telephony.Sms.TYPE,
                        Telephony.Sms.THREAD_ID
                    ),
                    "_id > ?",
                    arrayOf(currentLastId.toString()),
                    "_id ASC"
                )

                cursor?.use {
                    if (it.count == 0) {
                        Log.d("ONREAD_CONSISTENCY", "No new SMS/RCS messages to process (lastProcessedSmsId=$currentLastId)")
                        return@launch
                    }

                    Log.d("ONREAD_CONSISTENCY", "Polling content://sms: found ${it.count} new entries (lastProcessedSmsId=$currentLastId)")

                    val contactDao = database.contactDao()
                    val settingsRepository = SettingsRepository(context)

                    val savedContactsOnly = settingsRepository.savedContactsOnlyFlow.first()
                    val defaultDelay = settingsRepository.defaultDelayMinutesFlow.first()
                    val defaultContactReminderEnabled = settingsRepository.defaultContactReminderEnabled.first()
                    val mutableContactSettings = contactDao.getAllContactSettings().first().toMutableList()

                    while (it.moveToNext()) {
                        val idIndex = it.getColumnIndex(Telephony.Sms._ID)
                        val addressIndex = it.getColumnIndex(Telephony.Sms.ADDRESS)
                        val bodyIndex = it.getColumnIndex(Telephony.Sms.BODY)
                        val dateIndex = it.getColumnIndex(Telephony.Sms.DATE)
                        val typeIndex = it.getColumnIndex(Telephony.Sms.TYPE)
                        val threadIdIndex = it.getColumnIndex(Telephony.Sms.THREAD_ID)

                        val id = if (idIndex != -1) it.getLong(idIndex) else 0L
                        val rawAddress = if (addressIndex != -1) it.getString(addressIndex) else null
                        val body = if (bodyIndex != -1) it.getString(bodyIndex) else null
                        val rawDate = if (dateIndex != -1) it.getLong(dateIndex) else System.currentTimeMillis()
                        val type = if (typeIndex != -1) it.getInt(typeIndex) else 1
                        val threadId = if (threadIdIndex != -1) it.getLong(threadIdIndex) else null

                        if (id <= currentLastId) {
                            Log.d("ONREAD_CONSISTENCY", "SMS Message ID $id already processed (currentLastId=$currentLastId). Skipping.")
                            continue
                        }

                        lastProcessedSmsId.updateAndGet { current -> maxOf(current, id) }

                        val dateMs = normalizeSmsTimestamp(rawDate)

                        Log.d("ONREAD_CONSISTENCY", "Detected sourceType=SMS sourceMessageId=$id, type=$type, rawAddress='$rawAddress', threadId=$threadId, dateMs=$dateMs, body='$body'")

                        if (!isNewMessage(dateMs, observerStartTime, id, initialMaxSmsId)) {
                            Log.d("ONREAD_CONSISTENCY", "Skipping historical SMS/RCS Message ID $id (dateMs=$dateMs, observerStartTime=$observerStartTime, initialMaxSmsId=$initialMaxSmsId)")
                            continue
                        }

                        val resolvedAddress = resolveAddress(context, rawAddress, threadId)

                        if (resolvedAddress.isNullOrEmpty() && threadId != null && threadId > 0L) {
                            Log.d("ONREAD_CONSISTENCY", "Using thread identity for SMS/RCS message $id: threadId=$threadId, rawAddress='$rawAddress'")
                        }

                        if (resolvedAddress.isNullOrEmpty()) {
                            Log.d("ONREAD_CONSISTENCY", "SMS/RCS address could not be resolved for message $id. Skipping.")
                            continue
                        }

                        Log.d("ONREAD_CONSISTENCY", "SMS sourceMessageId=$id sender before normalization='$rawAddress', after normalization='$resolvedAddress', threadId=$threadId")

                        when (type) {
                            Telephony.Sms.MESSAGE_TYPE_INBOX -> {
                                Log.d("ONREAD_CONSISTENCY", "Processing INCOMING SMS/RCS from $resolvedAddress (id: $id, date: $dateMs, threadId: $threadId)")
                                processIncomingMessage(
                                    senderAddress = resolvedAddress,
                                    body = body,
                                    subject = null,
                                    timestampMs = dateMs,
                                    sourceTag = "RCS/SMS",
                                    sourceType = "SMS",
                                    sourceMessageId = id.toString(),
                                    savedContactsOnly = savedContactsOnly,
                                    defaultDelay = defaultDelay,
                                    defaultContactReminderEnabled = defaultContactReminderEnabled,
                                    mutableContactSettings = mutableContactSettings,
                                    threadId = threadId ?: 0L
                                )
                            }
                            Telephony.Sms.MESSAGE_TYPE_SENT, Telephony.Sms.MESSAGE_TYPE_OUTBOX -> {
                                Log.d("ONREAD_CONSISTENCY", "Processing OUTGOING SMS/RCS to $resolvedAddress (id: $id)")
                                processOutgoingMessage(resolvedAddress, threadId ?: 0L, dateMs)
                            }
                            else -> {
                                Log.d("ONREAD_CONSISTENCY", "Unhandled SMS/RCS type $type for message $id")
                            }
                        }
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException polling SMS in ContentObserver", e)
            } catch (e: Exception) {
                Log.e(TAG, "Error polling SMS in ContentObserver", e)
            }
        }
    }

    private fun pollLatestMms() {
        scope.launch {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                Log.d("ONREAD_CONSISTENCY", "READ_SMS permission not granted. Skipping pollLatestMms.")
                return@launch
            }
            try {
                if (lastProcessedMmsId.get() == -1L) {
                    try {
                        val mmsCursor = context.contentResolver.query(
                            Uri.parse("content://mms"),
                            arrayOf(Telephony.Mms._ID),
                            null, null,
                            "_id DESC LIMIT 1"
                        )
                        mmsCursor?.use {
                            if (it.moveToFirst()) {
                                val idIndex = it.getColumnIndex(Telephony.Mms._ID)
                                if (idIndex != -1) {
                                    val maxId = it.getLong(idIndex)
                                    initialMaxMmsId = maxId
                                    lastProcessedMmsId.set(maxId)
                                }
                            } else {
                                initialMaxMmsId = 0L
                                lastProcessedMmsId.set(0L)
                            }
                        }
                    } catch (e: SecurityException) {
                        Log.w(TAG, "SecurityException initializing last processed MMS pointer", e)
                        return@launch
                    } catch (e: Exception) {
                        Log.e(TAG, "Error initializing last processed MMS pointer", e)
                        return@launch
                    }
                }

                val currentLastId = lastProcessedMmsId.get()
                val cursor = context.contentResolver.query(
                    Uri.parse("content://mms"),
                    arrayOf(
                        Telephony.Mms._ID,
                        Telephony.Mms.MESSAGE_BOX,
                        "m_type",
                        Telephony.Mms.DATE,
                        Telephony.Mms.SUBJECT,
                        Telephony.Mms.THREAD_ID
                    ),
                    "_id > ?",
                    arrayOf(currentLastId.toString()),
                    "_id ASC"
                )

                cursor?.use {
                    if (it.count == 0) {
                        Log.d("ONREAD_CONSISTENCY", "No new MMS messages to process (lastProcessedMmsId=$currentLastId)")
                        return@launch
                    }

                    Log.d("ONREAD_CONSISTENCY", "Polling content://mms: found ${it.count} new entries (lastProcessedMmsId=$currentLastId)")

                    val contactDao = database.contactDao()
                    val settingsRepository = SettingsRepository(context)

                    val savedContactsOnly = settingsRepository.savedContactsOnlyFlow.first()
                    val defaultDelay = settingsRepository.defaultDelayMinutesFlow.first()
                    val defaultContactReminderEnabled = settingsRepository.defaultContactReminderEnabled.first()
                    val mutableContactSettings = contactDao.getAllContactSettings().first().toMutableList()

                    while (it.moveToNext()) {
                        val idIndex = it.getColumnIndex(Telephony.Mms._ID)
                        val msgBoxIndex = it.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
                        val mTypeIndex = it.getColumnIndex("m_type")
                        val dateIndex = it.getColumnIndex(Telephony.Mms.DATE)
                        val subIndex = it.getColumnIndex(Telephony.Mms.SUBJECT)
                        val threadIdIndex = it.getColumnIndex(Telephony.Mms.THREAD_ID)

                        val id = if (idIndex != -1) it.getLong(idIndex) else 0L
                        val msgBox = if (msgBoxIndex != -1) it.getInt(msgBoxIndex) else 0
                        val mType = if (mTypeIndex != -1) it.getInt(mTypeIndex) else 0
                        val rawDate = if (dateIndex != -1) it.getLong(dateIndex) else System.currentTimeMillis()
                        val subject = if (subIndex != -1) it.getString(subIndex) else null
                        val threadId = if (threadIdIndex != -1) it.getLong(threadIdIndex) else null

                        if (id <= currentLastId) {
                            Log.d("ONREAD_CONSISTENCY", "MMS Message ID $id already processed (currentLastId=$currentLastId). Skipping.")
                            continue
                        }

                        lastProcessedMmsId.updateAndGet { current -> maxOf(current, id) }

                        val dateMs = normalizeMmsTimestamp(rawDate)

                        Log.d("ONREAD_CONSISTENCY", "Detected sourceType=MMS sourceMessageId=$id, msgBox=$msgBox, mType=$mType, threadId=$threadId, dateMs=$dateMs")

                        if (!isNewMessage(dateMs, observerStartTime, id, initialMaxMmsId)) {
                            Log.d("ONREAD_CONSISTENCY", "Skipping historical MMS Message ID $id (dateMs=$dateMs, observerStartTime=$observerStartTime, initialMaxMmsId=$initialMaxMmsId)")
                            continue
                        }

                        val isIncoming = isIncomingMms(msgBox, mType)
                        val isOutgoing = isOutgoingMms(msgBox, mType)

                        if (isIncoming) {
                            val senders = getMmsAddresses(id, PDU_HEADER_FROM)
                            var rawSender = senders.firstOrNull()
                            Log.d("ONREAD_CONSISTENCY", "MMS id=$id PDU_HEADER_FROM (type 137) rawSender='$rawSender'")
                            if (rawSender.isNullOrBlank() && threadId != null && threadId > 0) {
                                rawSender = resolveAddress(context, null, threadId)
                                Log.d("ONREAD_CONSISTENCY", "MMS id=$id fallback resolveAddress for threadId=$threadId: rawSender='$rawSender'")
                            }
                            // A numeric MMS address can be a canonical-address
                            // provider token. Always resolve it before contact
                            // matching; otherwise group senders become duplicate
                            // contacts keyed by the token.
                            val sender = resolveAddress(context, rawSender, threadId)
                            if (sender == null) {
                                Log.d("ONREAD_CONSISTENCY", "MMS sender address is null or empty for message $id. Skipping.")
                                continue
                            }
                            Log.d("ONREAD_CONSISTENCY", "MMS sourceMessageId=$id sender before normalization='$rawSender', after normalization='$sender', threadId=$threadId")

                            val body = extractMmsTextPart(id)

                            processIncomingMessage(
                                senderAddress = sender,
                                body = body,
                                subject = subject,
                                timestampMs = dateMs,
                                sourceTag = "MMS",
                                    sourceType = "MMS",
                                    sourceMessageId = id.toString(),
                                savedContactsOnly = savedContactsOnly,
                                defaultDelay = defaultDelay,
                                defaultContactReminderEnabled = defaultContactReminderEnabled,
                                mutableContactSettings = mutableContactSettings,
                                threadId = threadId ?: 0L
                            )
                        } else if (isOutgoing) {
                            var recipients = getMmsAddresses(id, PDU_HEADER_TO)
                            if (recipients.isEmpty() && threadId != null && threadId > 0) {
                                recipients = getAddressesForThread(context, threadId)
                            }
                            val resolvedRecipients = recipients.mapNotNull { recipient ->
                                resolveAddress(context, recipient, threadId)
                            }.distinct()
                            Log.d("ONREAD_CONSISTENCY", "Processing OUTGOING MMS (id: $id) to recipients: $resolvedRecipients")
                            for (recipient in resolvedRecipients) {
                                processOutgoingMessage(recipient, threadId ?: 0L, dateMs)
                            }
                        } else {
                            Log.d("ONREAD_CONSISTENCY", "Unhandled MMS msg_box $msgBox, m_type $mType for message $id")
                        }
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException polling MMS in ContentObserver", e)
            } catch (e: Exception) {
                Log.e(TAG, "Error polling MMS in ContentObserver", e)
            }
        }
    }

    private suspend fun processIncomingMessage(
        senderAddress: String,
        body: String?,
        subject: String? = null,
        timestampMs: Long,
        sourceTag: String,
        sourceType: String,
        sourceMessageId: String,
        savedContactsOnly: Boolean,
        defaultDelay: Int,
        defaultContactReminderEnabled: Boolean,
        mutableContactSettings: MutableList<ContactSettingEntity>,
        threadId: Long = 0L
    ) {
        val reminderDao = database.reminderDao()
        val contactDao = database.contactDao()
        val groupDao = database.groupDao()
        val conversationThreadId = threadId.takeIf { it > 0L }
            ?: senderAddress.removePrefix("thread:").toLongOrNull()?.takeIf { it > 0L }
            ?: 0L
        // Some providers expose only a synthetic thread token as the sender
        // address. Resolve a one-participant thread before deciding that it
        // is a group, otherwise individual reminders are displayed as
        // "Group conversation" and cannot resolve the contact name.
        val threadParticipants = if (
            senderAddress.startsWith("thread:") && conversationThreadId > 0L
        ) {
            getAddressesForThread(context, conversationThreadId)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy {
                    it.filter(Char::isDigit).takeLast(10).ifBlank { it.lowercase() }
                }
        } else {
            emptyList()
        }
        val effectiveSenderAddress = if (threadParticipants.size == 1) {
            threadParticipants.first()
        } else {
            senderAddress
        }
        val groupConversation = isGroupConversation(effectiveSenderAddress, conversationThreadId)

        val isSaved = ContactSyncHelper.isContactSaved(context, effectiveSenderAddress)
        // A group participant may not be saved individually, while the
        // provider still gives us a real conversation and sender identity.
        // Do not hide the group message or manufacture a contact for it.
        if (!shouldProcessSms(savedContactsOnly, isSaved) && conversationThreadId <= 0L) {
            Log.d("ONREAD_CONSISTENCY", "Skipping incoming $sourceTag from $senderAddress: savedContactsOnly is true and contact is not saved in contacts.")
            return
        }

        val normalizedAddress = if (groupConversation || effectiveSenderAddress.startsWith("thread:")) {
            effectiveSenderAddress.trim()
        } else {
            effectiveSenderAddress.replace(Regex("[^0-9+]"), "")
                .ifEmpty { effectiveSenderAddress.trim() }
        }
        val isSyntheticThreadIdentity = groupConversation || effectiveSenderAddress.startsWith("thread:")
        val contactPhoneNumber = if (isSyntheticThreadIdentity) "" else normalizedAddress

        var contactSetting = if (isSyntheticThreadIdentity) {
            null
        } else {
            mutableContactSettings.find { setting ->
                contactAddressesMatch(setting.phoneNumber, normalizedAddress)
            }
        }

        Log.d(
            "ONREAD_CONSISTENCY",
            "Incoming contact lookup: rawSender='$senderAddress', resolvedSender='$normalizedAddress', " +
                "threadId=$conversationThreadId, group=${groupConversation}, matched=${contactSetting?.contactId}"
        )

        if (contactSetting == null) {
            val contactId = if (conversationThreadId > 0L) {
                "group_$conversationThreadId"
            } else {
                "${sourceTag.lowercase().replace('/', '_')}_${System.currentTimeMillis()}_${normalizedAddress.takeLast(6)}"
            }
            val displayName = if (isSyntheticThreadIdentity) {
                "Group conversation"
            } else {
                getContactName(context, effectiveSenderAddress)
            }
            contactSetting = ContactSettingEntity(
                contactId = contactId,
                phoneNumber = contactPhoneNumber,
                displayName = displayName,
                isReminderEnabled = defaultContactReminderEnabled,
                customDelayMinutes = null,
                isSavedContact = isSaved
            )
            if (conversationThreadId <= 0L) {
                contactDao.insertContactSetting(contactSetting)
                mutableContactSettings.add(contactSetting)
                Log.d("ONREAD_CONSISTENCY", "Created ContactSettingEntity ${contactSetting.contactId} for resolved sender $normalizedAddress ($displayName, isSavedContact=$isSaved)")
            } else {
                Log.d("ONREAD_CONSISTENCY", "Using ephemeral group participant setting for threadId=$conversationThreadId, sender=$normalizedAddress")
            }
        }

        val groups = groupDao.getAllGroups().first()
        val group = groups.find { it.id == contactSetting.groupId }

        val resolved = ReminderSchedulingHelper.resolveSettings(
            contact = contactSetting,
            group = group,
            defaultDelayMinutes = defaultDelay,
            timestampMs = timestampMs
        )

        if (!resolved.isReminderEnabled) {
            Log.d("ONREAD_CONSISTENCY", "Skipping incoming $sourceTag from $senderAddress: reminders disabled for contact ${contactSetting.displayName} or group")
            return
        }

        val triggerTime = resolved.triggerTime
        val messageText = determineMmsBody(body, subject)

        val reminder = ReminderEntity(
            // Phone number is a contact field, never the synthetic thread
            // identity. The real conversation key is stored in threadId.
            phoneNumber = contactSetting.phoneNumber,
            contactName = contactSetting.displayName,
            messageBody = messageText,
            timestamp = timestampMs,
            triggerTime = triggerTime,
            status = "PENDING",
            threadId = conversationThreadId,
            sourceType = sourceType,
            sourceMessageId = sourceMessageId
        )
        val reminderRepository =
            ReminderRepository(reminderDao)

        val reminderId = reminderRepository.replacePendingReminderForIncomingMessage(
            context = context,
            reminder = reminder
        )

        if (reminderId > 0L) {

            Log.d(
                "ONREAD_CONSISTENCY",
                "Created newest reminder ID $reminderId for " +
                        "${contactSetting.displayName} " +
                        "($senderAddress), triggerTime: $triggerTime, " +
                        "threadId: $conversationThreadId"
            )

        } else {
            Log.d(
                "ONREAD_CONSISTENCY",
                "Could not create reminder for $senderAddress"
            )
            return
        }
    }

    /**
     * Thread IDs also exist for one-to-one chats, so a positive ID alone is
     * not enough to classify a message as a group message. The provider's
     * participant list is the discriminator; an explicit synthetic thread
     * address is already a conversation identity.
     */
    private fun isGroupConversation(senderAddress: String, threadId: Long): Boolean {
        if (threadId <= 0L) return false
        if (senderAddress.startsWith("thread:")) return true

        val participants = getAddressesForThread(context, threadId)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.filter(Char::isDigit).takeLast(10).ifBlank { it.lowercase() } }

        return participants.size > 1
    }

    private suspend fun processOutgoingMessage(
        recipientAddress: String,
        threadId: Long = 0L,
        timestampMs: Long
    ) {
        val reminderRepository = ReminderRepository(database.reminderDao())
        val cleanDigits = recipientAddress.filter { it.isDigit() }
        val normalized = recipientAddress.replace(Regex("[^0-9+]"), "")
            .ifEmpty { recipientAddress }
        val dismissedByConversation = reminderRepository.dismissPendingReminderForResponse(
            context = context,
            phoneNumber = normalized,
            threadId = threadId,
            responseTimestamp = timestampMs
        )

        // A group reply must remain thread-based. Only a one-to-one thread may
        // use the phone fallback, because group participants can share phone
        // numbers with unrelated individual reminders.
        val participantAddresses = if (threadId > 0L) {
            getAddressesForThread(context, threadId)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy {
                    it.filter(Char::isDigit).takeLast(10).ifBlank { it.lowercase() }
                }
        } else {
            emptyList()
        }
        val isIndividualConversation = threadId <= 0L || participantAddresses.size <= 1
        val individualPhoneCandidates = buildList {
            if (participantAddresses.size == 1) add(participantAddresses.first())
            add(normalized)
            if (cleanDigits.isNotEmpty()) add(cleanDigits)
            if (recipientAddress != normalized && recipientAddress != cleanDigits) {
                add(recipientAddress)
            }
        }.distinct()

        if (!dismissedByConversation && isIndividualConversation) {
            for (candidate in individualPhoneCandidates) {
                if (reminderRepository.dismissActiveRemindersForNumber(context, candidate)) {
                    break
                }
            }
        }

        if (!dismissedByConversation && isIndividualConversation) {
            // Preserve Merge 49's pending-only fallback for legacy rows.
            reminderRepository.dismissPendingRemindersForNumber(context, normalized)
            if (cleanDigits.isNotEmpty() && cleanDigits != normalized) {
                reminderRepository.dismissPendingRemindersForNumber(context, cleanDigits)
            }
            if (recipientAddress != normalized && recipientAddress != cleanDigits) {
                reminderRepository.dismissPendingRemindersForNumber(context, recipientAddress)
            }
        }
        Log.d(
            "ONREAD_CONSISTENCY",
            "Processed outgoing response: rawRecipient='$recipientAddress', " +
                "resolvedRecipient='$normalized', threadId=$threadId, " +
                "matchedByConversation=$dismissedByConversation"
        )
    }

    /**
     * Some messaging providers update a conversation/thread URI without
     * producing a row that is visible to the incremental SMS-ID poll. The
     * pre-existing response path explicitly checked those updates; keep that
     * detection while using the current exact reminder matcher.
     */
    private fun checkThreadUpdatesForUri(uri: Uri?) {
        scope.launch {
            try {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                    return@launch
                }
                val threadId = uri?.lastPathSegment?.toLongOrNull()
                if (threadId != null && threadId > 0L) {
                    checkOutgoingForThread(threadId)
                } else {
                    checkRecentOutgoingThreads()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error checking thread updates for URI $uri", e)
            }
        }
    }

    private suspend fun checkOutgoingForThread(threadId: Long) {
        try {
            val smsUri = Uri.parse("content://sms")
            var outgoingTimestamp = System.currentTimeMillis()
            var isOutgoing = false
            context.contentResolver.query(
                smsUri,
                arrayOf(Telephony.Sms.TYPE, Telephony.Sms.DATE),
                "thread_id = ?",
                arrayOf(threadId.toString()),
                "date DESC LIMIT 1"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val typeIndex = cursor.getColumnIndex(Telephony.Sms.TYPE)
                    val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
                    val type = if (typeIndex != -1) cursor.getInt(typeIndex) else -1
                    val rawDate = if (dateIndex != -1) cursor.getLong(dateIndex) else 0L
                    outgoingTimestamp = normalizeSmsTimestamp(rawDate)
                    isOutgoing = type == Telephony.Sms.MESSAGE_TYPE_SENT ||
                        type == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                }
            }

            if (isOutgoing) {
                val addresses = getAddressesForThread(context, threadId)
                if (addresses.isEmpty()) {
                    processOutgoingMessage("thread:$threadId", threadId, outgoingTimestamp)
                } else {
                    for (address in addresses) {
                        processOutgoingMessage(address, threadId, outgoingTimestamp)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error checking outgoing for threadId $threadId", e)
        }
    }

    private suspend fun checkRecentOutgoingThreads() {
        try {
            val cutoffTime = System.currentTimeMillis() - 30_000L
            context.contentResolver.query(
                Uri.parse("content://sms"),
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.THREAD_ID, Telephony.Sms.DATE),
                "type IN (?, ?) AND date >= ?",
                arrayOf(
                    Telephony.Sms.MESSAGE_TYPE_SENT.toString(),
                    Telephony.Sms.MESSAGE_TYPE_OUTBOX.toString(),
                    cutoffTime.toString()
                ),
                "date DESC LIMIT 5"
            )?.use { cursor ->
                val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val threadIdIndex = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext()) {
                    val rawAddress = if (addressIndex != -1) cursor.getString(addressIndex) else null
                    val threadId = if (threadIdIndex != -1) cursor.getLong(threadIdIndex) else 0L
                    val rawDate = if (dateIndex != -1) cursor.getLong(dateIndex) else 0L
                    val timestamp = normalizeSmsTimestamp(rawDate)
                    val resolved = resolveAddress(context, rawAddress, threadId)
                    processOutgoingMessage(
                        resolved ?: "thread:$threadId",
                        threadId,
                        timestamp
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error checking recent outgoing threads", e)
        }
    }

    private fun contactAddressesMatch(first: String, second: String): Boolean {
        val firstDigits = first.filter { it.isDigit() }
        val secondDigits = second.filter { it.isDigit() }
        if (firstDigits.isEmpty() || secondDigits.isEmpty()) {
            return first.trim().equals(second.trim(), ignoreCase = true)
        }
        if (firstDigits == secondDigits) return true
        if (firstDigits.length >= 10 && secondDigits.length >= 10 &&
            firstDigits.takeLast(10) == secondDigits.takeLast(10)
        ) return true
        return firstDigits.endsWith(secondDigits) || secondDigits.endsWith(firstDigits)
    }

    private fun getMmsAddresses(mmsId: Long, targetType: Int): List<String> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val addresses = mutableListOf<String>()
        try {
            val addrUri = Uri.parse("content://mms/$mmsId/addr")
            val cursor = context.contentResolver.query(
                addrUri,
                arrayOf("address", "type"),
                null, null, null
            )
            cursor?.use {
                val addressIndex = it.getColumnIndex("address")
                val typeIndex = it.getColumnIndex("type")
                while (it.moveToNext()) {
                    val type = if (typeIndex != -1) it.getInt(typeIndex) else -1
                    if (type == targetType && addressIndex != -1) {
                        val rawAddr = it.getString(addressIndex)
                        Log.d("ONREAD_CONSISTENCY", "Query content://mms/$mmsId/addr for type $targetType: rawAddr='$rawAddr'")
                        cleanMmsAddress(rawAddr)?.let { cleaned ->
                            addresses.add(cleaned)
                            Log.d("ONREAD_CONSISTENCY", "Resolved/Cleaned MMS address for type $targetType: '$cleaned'")
                        }
                    }
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException fetching MMS addresses for mmsId=$mmsId, targetType=$targetType", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching MMS addresses for mmsId=$mmsId, targetType=$targetType", e)
        }
        return addresses
    }

    private fun extractMmsTextPart(mmsId: Long): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        var extractedText: String? = null
        try {
            val partUri = Uri.parse("content://mms/$mmsId/part")
            var cursor = context.contentResolver.query(
                partUri,
                arrayOf("_id", "ct", "text"),
                null, null, null
            )

            if (cursor == null || cursor.count == 0) {
                cursor?.close()
                cursor = context.contentResolver.query(
                    Uri.parse("content://mms/part"),
                    arrayOf("_id", "ct", "text"),
                    "mid = ?",
                    arrayOf(mmsId.toString()),
                    null
                )
            }

            cursor?.use {
                val idIndex = it.getColumnIndex("_id")
                val ctIndex = it.getColumnIndex("ct")
                val textIndex = it.getColumnIndex("text")

                val textParts = mutableListOf<String>()

                while (it.moveToNext()) {
                    val ct = if (ctIndex != -1) it.getString(ctIndex) else null
                    if (ct != null && ct.contains("text", ignoreCase = true)) {
                        val text = if (textIndex != -1) it.getString(textIndex) else null
                        if (!text.isNullOrBlank()) {
                            textParts.add(text)
                        } else if (idIndex != -1) {
                            val partId = it.getLong(idIndex)
                            val partDataUri = Uri.parse("content://mms/part/$partId")
                            try {
                                val streamText = context.contentResolver.openInputStream(partDataUri)?.use { stream ->
                                    stream.bufferedReader().use { reader -> reader.readText() }
                                }
                                if (!streamText.isNullOrBlank()) {
                                    textParts.add(streamText)
                                }
                            } catch (e: SecurityException) {
                                Log.w(TAG, "SecurityException reading text part stream for part $partId", e)
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to read text part stream for part $partId", e)
                            }
                        }
                    }
                }
                if (textParts.isNotEmpty()) {
                    extractedText = textParts.joinToString("\n")
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException extracting MMS body for message $mmsId", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting MMS body for message $mmsId", e)
        }

        return extractedText?.trim()?.ifEmpty { null }
    }

    private fun getContactName(context: Context, phoneNumber: String): String {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return phoneNumber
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
                        return cursor.getString(nameIndex) ?: phoneNumber
                    }
                }
            }
            phoneNumber
        } catch (_: SecurityException) {
            phoneNumber
        } catch (_: Exception) {
            phoneNumber
        }
    }

    private fun scheduleReminderAlarm(context: Context, reminderId: Long, triggerTime: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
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
            Log.d(RCS_LOG_TAG, "Scheduled alarm for reminder ID $reminderId at triggerTime $triggerTime")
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

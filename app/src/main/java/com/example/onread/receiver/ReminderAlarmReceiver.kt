package com.example.onread.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.example.onread.data.database.AppDatabase
import com.example.onread.data.repository.MessageDirection
import com.example.onread.data.repository.ReminderRepository
import com.example.onread.data.repository.SettingsRepository
import com.example.onread.util.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReminderAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ReminderAlarmReceiver"
        const val ACTION_SNOOZE = "com.example.onread.ACTION_SNOOZE"
        const val ACTION_REPLY_REMINDER = "com.example.onread.ACTION_REPLY_REMINDER"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra("EXTRA_REMINDER_ID", -1L)
        Log.d(TAG, "onReceive triggered with reminderId: $reminderId, action: ${intent.action}")

        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val database = AppDatabase.getDatabase(context)
                val reminderDao = database.reminderDao()
                val repository = ReminderRepository(reminderDao)

                if (intent.action == ACTION_REPLY_REMINDER) {
                    val remoteInputResults = RemoteInput.getResultsFromIntent(intent)
                    val replyText = remoteInputResults?.getCharSequence(NotificationHelper.KEY_TEXT_REPLY)?.toString() ?: ""
                    val phoneNumber = intent.getStringExtra("EXTRA_PHONE_NUMBER") ?: ""
                    val threadId = intent.getLongExtra("EXTRA_THREAD_ID", 0L)

                    val reminder = if (reminderId != -1L) reminderDao.getReminderById(reminderId).first() else null
                    val targetAddress = phoneNumber.ifBlank { reminder?.phoneNumber ?: "" }
                    val targetThreadId = if (threadId > 0L) threadId else (reminder?.threadId ?: 0L)

                    Log.d(TAG, "ACTION_REPLY_REMINDER handling reply to '$targetAddress' / threadId $targetThreadId, replyText: '$replyText'")

                    if (targetAddress.isNotBlank()) {
                        repository.handleIncomingAndReplyText(
                            senderOrThreadId = targetAddress,
                            direction = MessageDirection.OUTGOING_REPLY,
                            timestamp = System.currentTimeMillis(),
                            context = context,
                            messageBody = replyText
                        )
                    }
                    if (targetThreadId > 0L) {
                        repository.handleIncomingAndReplyText(
                            senderOrThreadId = targetThreadId.toString(),
                            direction = MessageDirection.OUTGOING_REPLY,
                            timestamp = System.currentTimeMillis(),
                            context = context,
                            messageBody = replyText
                        )
                    }
                    if (reminderId != -1L) {
                        NotificationHelper.cancelReminderAlarm(context, reminderId)
                        try {
                            NotificationManagerCompat.from(context).cancel(reminderId.toInt())
                        } catch (_: Exception) {
                        }
                    }
                    return@launch
                }

                if (reminderId == -1L) {
                    Log.d(TAG, "Invalid reminderId received (-1L)")
                    return@launch
                }

                val settingsRepository = SettingsRepository(context)

                val snoozeEnabled = settingsRepository.snoozeEnabledFlow.first()
                val snoozeDurationMinutes = settingsRepository.snoozeDurationMinutesFlow.first()
                val maxSnoozeCount = settingsRepository.maxSnoozeCountFlow.first()

                val reminder = reminderDao.getReminderById(reminderId).first()
                Log.d(TAG, "Database operation: Fetched reminder for ID $reminderId: $reminder")

                if (reminder != null && reminder.status == "PENDING") {
                    if (intent.action == ACTION_SNOOZE) {
                        if (snoozeEnabled && reminder.snoozeCount < maxSnoozeCount) {
                            val newSnoozeCount = reminder.snoozeCount + 1
                            val newTriggerTime = System.currentTimeMillis() + (snoozeDurationMinutes * 60 * 1000L)

                            val updatedReminder = reminder.copy(
                                triggerTime = newTriggerTime,
                                snoozeCount = newSnoozeCount
                            )
                        }

                        Log.d(
                            TAG,
                            "Snoozed reminder ID $reminderId"
                        )
                    } else {
                        Log.d(
                            TAG,
                            "Snooze rejected"
                        )
                    }

                    return@launch
                }

                if (reminder.status != "PENDING") {
                    Log.d(TAG, "Reminder ID $reminderId is no longer pending; not showing notification")
                    return@launch
                }

                // Check the database again immediately before showing
                // the notification. This prevents a dismissed reminder
                // from being displayed if its alarm was already firing.
                val latestReminder =
                    reminderDao.getReminderById(reminderId).first()

                if (
                    latestReminder == null ||
                    latestReminder.status != "PENDING"
                ) {
                    Log.d(
                        TAG,
                        "Not showing cancelled reminder ID " +
                                "$reminderId. Status: " +
                                "${latestReminder?.status}"
                    )
                    return@launch
                }

                NotificationHelper.showReminderNotification(
                    context,
                    latestReminder.id,
                    latestReminder.contactName,
                    latestReminder.messageBody,
                    snoozeEnabled,
                    snoozeDurationMinutes,
                    maxSnoozeCount,
                    latestReminder.snoozeCount,
                    latestReminder.phoneNumber,
                    latestReminder.threadId
                )

                // Delivery ends the current reminder lifecycle.  A snooze
                // action can transition SENT back to PENDING and schedule the
                // same record again, so it is not lost from snooze handling.
                reminderDao.updateReminder(latestReminder.copy(status = "SENT"))

                Log.d(
                    TAG,
                    "Posted notification for reminder ID " +
                            "$reminderId (${latestReminder.contactName}); sourceType=${latestReminder.sourceType}, " +
                            "sourceMessageId=${latestReminder.sourceMessageId}, status=${latestReminder.status}"
                )
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Error processing reminder ID $reminderId",
                    e
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

package com.example.onread.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.example.onread.MainActivity
import com.example.onread.receiver.ReminderAlarmReceiver
import com.example.onread.R

object NotificationHelper {
    const val CHANNEL_ID = "text_reminders_channel"
    const val KEY_TEXT_REPLY = "key_text_reply"
    private const val CHANNEL_NAME = "Text Reminders"
    private const val CHANNEL_DESCRIPTION = "Reminders to reply to text messages"
    private const val TAG = "NotificationHelper"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, importance).apply {
                description = CHANNEL_DESCRIPTION
            }
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun getMessagingAppIntent(phoneNumber: String, threadId: Long): Intent {
        return if (threadId > 0L) {
            Intent(Intent.ACTION_VIEW, Uri.parse("content://mms-sms/conversations/$threadId")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phoneNumber")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun showReminderNotification(
        context: Context,
        reminderId: Long,
        contactName: String,
        messageBody: String,
        snoozeEnabled: Boolean = true,
        snoozeDurationMinutes: Int = 15,
        maxSnoozeCount: Int = 3,
        currentSnoozeCount: Int = 0,
        phoneNumber: String = "",
        threadId: Long = 0L
    ) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("OPEN_DASHBOARD", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_onread_notification)
            .setContentTitle("$contactName is waiting to hear from you")
            .setContentText(messageBody)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel("Reply")
            .build()

        val replyIntent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderAlarmReceiver.ACTION_REPLY_REMINDER
            putExtra("EXTRA_REMINDER_ID", reminderId)
            putExtra("EXTRA_PHONE_NUMBER", phoneNumber)
            putExtra("EXTRA_THREAD_ID", threadId)
        }

        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            (reminderId + 300000).toInt(),
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_menu_send,
            "Reply",
            replyPendingIntent
        ).addRemoteInput(remoteInput).build()

        builder.addAction(replyAction)

        if (phoneNumber.isNotBlank() || threadId > 0L) {
            val chatIntent = getMessagingAppIntent(phoneNumber, threadId)
            val chatPendingIntent = PendingIntent.getActivity(
                context,
                (reminderId + 200000).toInt(),
                chatIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Text Back", chatPendingIntent)
        }

        if (snoozeEnabled && currentSnoozeCount < maxSnoozeCount) {
            val snoozeIntent = Intent(context, ReminderAlarmReceiver::class.java).apply {
                action = ReminderAlarmReceiver.ACTION_SNOOZE
                putExtra("EXTRA_REMINDER_ID", reminderId)
            }
            val snoozePendingIntent = PendingIntent.getBroadcast(
                context,
                (reminderId + 100000).toInt(),
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Remind me in $snoozeDurationMinutes min", snoozePendingIntent)
        }

        try {
            with(NotificationManagerCompat.from(context)) {
                notify(reminderId.toInt(), builder.build())
            }
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    fun scheduleReminderAlarm(context: Context, reminderId: Long, triggerTime: Long) {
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
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException setting exact alarm, falling back to standard alarm", e)
            try {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            } catch (ex: Exception) {
                Log.e(TAG, "Failed to schedule alarm for reminder ID $reminderId", ex)
            }
        }
    }

    fun cancelReminderAlarm(context: Context, reminderId: Long) {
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
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
            Log.d(TAG, "Cancelled alarm for reminder ID $reminderId")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cancel alarm for reminder ID $reminderId", e)
        }
    }
}
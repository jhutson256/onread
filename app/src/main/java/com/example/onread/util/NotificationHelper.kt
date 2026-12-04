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
import com.example.onread.R
import com.example.onread.receiver.ReminderAlarmReceiver

object NotificationHelper {
    const val CHANNEL_ID = "text_reminders_channel"
    const val KEY_TEXT_REPLY = "key_text_reply"

    private const val CHANNEL_NAME = "Text Reminders"
    private const val CHANNEL_DESCRIPTION = "Reminders to reply to text messages"
    private const val TAG = "NotificationHelper"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = CHANNEL_DESCRIPTION
            }
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun getMessagingAppIntent(phoneNumber: String, threadId: Long): Intent {
        return if (threadId > 0L) {
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("content://mms-sms/conversations/$threadId")
            ).apply {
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
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("OPEN_DASHBOARD", true)
        }

        val contentPendingIntent = PendingIntent.getActivity(
            context,
            reminderId.toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_onread_notification)
            .setContentTitle("$contactName is waiting to hear from you")
            .setContentText(messageBody)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        // Use the Android system send icon so the project does not need a
        // custom R.drawable.ic_menu_send resource.
        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel("Reply")
            .build()


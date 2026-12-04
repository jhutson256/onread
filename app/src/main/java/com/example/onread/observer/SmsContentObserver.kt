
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

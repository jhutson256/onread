package com.example.onread.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.onread.data.entity.ReminderEntity
import com.example.onread.ui.viewmodel.DashboardViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = viewModel()
) {
    val reminders by viewModel.reminders.collectAsState()
    var selectedFilter by remember { mutableStateOf("PENDING") }
    val filteredReminders = remember(reminders, selectedFilter) {
        reminders.filter {
            when (selectedFilter) {
                "PENDING" -> it.status == "PENDING"
                "HANDLED" -> it.status == "HANDLED" || it.status == "SENT" || it.status == "DISMISSED"
                else -> true
            }
        }.sortedByDescending { it.timestamp }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 8.dp)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Waiting on you",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            // Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFilter == "PENDING",
                    onClick = { selectedFilter = "PENDING" },
                    label = { Text("Waiting") },
                    leadingIcon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) }
                )
                FilterChip(
                    selected = selectedFilter == "HANDLED",
                    onClick = { selectedFilter = "HANDLED" },
                    label = { Text("Done") },
                    leadingIcon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null) }
                )
                FilterChip(
                    selected = selectedFilter == "ALL",
                    onClick = { selectedFilter = "ALL" },
                    label = { Text("All") }
                )
            }

            if (filteredReminders.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "You're all caught up!",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredReminders, key = { it.id }) { reminder ->
                        ReminderCard(
                            reminder = reminder,
                            onDismiss = { viewModel.dismissReminder(reminder.id) },
                            onMarkHandled = { viewModel.markReminderHandled(reminder) },
                            onDelete = { viewModel.deleteReminder(reminder) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ReminderCard(
    reminder: ReminderEntity,
    onDismiss: () -> Unit,
    onMarkHandled: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()) }
    val timeFormatted = dateFormat.format(Date(reminder.timestamp))

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                openReminderConversation(context, reminder)
            },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = reminder.contactName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = when (reminder.status) {
                        "PENDING" -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = when (reminder.status) {
                            "PENDING" -> "Waiting"
                            "SENT" -> "Reminded"
                            "HANDLED", "DISMISSED" -> "Done"
                            else -> reminder.status.lowercase().replaceFirstChar { it.uppercase() }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        color = when (reminder.status) {
                            "PENDING" -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Text(
                text = if (reminder.phoneNumber.isBlank() && reminder.threadId > 0L) {
                    "Group conversation"
                } else {
                    reminder.phoneNumber
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = reminder.messageBody,
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Texted you on $timeFormatted",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete reminder", tint = MaterialTheme.colorScheme.error)
                }
                if (reminder.status == "PENDING") {
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onDismiss) {
                        Text("Skip")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = onMarkHandled) {
                        Text("I replied")
                    }
                }
            }
        }
    }
}

private fun openReminderConversation(context: Context, reminder: ReminderEntity) {
    if (reminder.threadId <= 0L) {
        if (reminder.phoneNumber.isBlank()) return
        try {
            context.startActivity(
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${reminder.phoneNumber}")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (e: ActivityNotFoundException) {
            e.printStackTrace()
        }
        return
    }

    val conversationUri = Uri.parse("content://mms-sms/conversations/${reminder.threadId}")
    val defaultSmsPackage = Telephony.Sms.getDefaultSmsPackage(context)
    val intents = buildList {
        // This is the standard conversation deep link used by Android SMS
        // providers. Try the default app first, then allow another capable
        // messaging app to handle it.
        add(Intent(Intent.ACTION_VIEW, conversationUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            defaultSmsPackage?.let { setPackage(it) }
        })
        add(Intent(Intent.ACTION_VIEW, conversationUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setDataAndType(conversationUri, "vnd.android-dir/mms-sms")
            defaultSmsPackage?.let { setPackage(it) }
        })
        add(Intent(Intent.ACTION_VIEW, conversationUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        add(Intent(Intent.ACTION_VIEW, conversationUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setDataAndType(conversationUri, "vnd.android-dir/mms-sms")
        })
    }

    for (intent in intents) {
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next provider-compatible form.
        }
    }

    // A few messaging apps do not expose the conversation content URI at all.
    // Opening the default app is the safest final fallback for a group, since
    // there is no single phone number that can be used with smsto:.
    if (defaultSmsPackage != null) {
        try {
            context.startActivity(
                context.packageManager.getLaunchIntentForPackage(defaultSmsPackage)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } ?: return
            )
        } catch (e: ActivityNotFoundException) {
            e.printStackTrace()
        }
    }
}
